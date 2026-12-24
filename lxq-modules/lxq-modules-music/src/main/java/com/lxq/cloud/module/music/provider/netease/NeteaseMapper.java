package com.lxq.cloud.module.music.provider.netease;

import com.fasterxml.jackson.databind.JsonNode;
import com.lxq.cloud.module.music.provider.LyricsAssembler;
import com.lxq.cloud.module.music.provider.MusicId;
import com.lxq.cloud.module.music.provider.MusicQuality;
import com.lxq.cloud.module.music.vo.MusicMembershipVO;
import com.lxq.cloud.module.music.vo.MusicPlaylistVO;
import com.lxq.cloud.module.music.vo.MusicTrackVO;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 网易云原始 JSON → 播放器结构（纯函数）。
 *
 * <p>网易云不同接口的歌曲字段名不一致：详情/歌单/每日推荐用缩写（ar/al/dt），搜索/新歌用全名
 * （artists/album/duration），这里两种都兼容。曲目不带 stream/lyrics（上层签发）。</p>
 *
 * @author lxq
 */
public final class NeteaseMapper
{
    private static final String P = MusicId.NETEASE;

    /** yrc 行头 [起始ms,时长ms] */
    private static final Pattern YRC_LINE = Pattern.compile("\\[(\\d+),(\\d+)]");

    /** yrc 字 (起始ms,时长ms,0)文本 */
    private static final Pattern YRC_WORD = Pattern.compile("\\((\\d+),(\\d+),\\d+\\)([^(\\r\\n]*)");

    private NeteaseMapper()
    {
    }

    public static MusicMembershipVO membership(JsonNode data, long now)
    {
        // 黑胶会员与音乐包可能重叠，按最后一项音乐权益的截止时间显示。自动续费标记不代表仍有效。
        long end = Math.max(data.path("associator").path("expireTime").asLong(-1),
                data.path("musicPackage").path("expireTime").asLong(-1));
        String userId = data.path("userId").asText(null);
        if (end > 0)
        {
            return new MusicMembershipVO(userId, end > now, end);
        }
        int vipType = data.path("vipType").asInt(-1);
        if (vipType >= 0)
        {
            return new MusicMembershipVO(userId, vipType > 0, null);
        }
        boolean empty = end == 0 || (data.path("associator").isNull() && data.path("musicPackage").isNull());
        return new MusicMembershipVO(userId, empty ? false : null, null);
    }

    /**
     * @param hasAccount 是否携带登录凭据：VIP/数字专辑仅在登录时预估可播（无权益时上游给试听片段）
     * @param qualityCap 站点音质上限
     */
    public static MusicTrackVO track(JsonNode song, boolean hasAccount, String qualityCap)
    {
        MusicTrackVO track = new MusicTrackVO();
        track.setId(song.path("id").asText());
        track.setTitle(song.path("name").asText(""));
        JsonNode artists = song.has("ar") ? song.path("ar") : song.path("artists");
        for (JsonNode node : artists)
        {
            MusicTrackVO.Artist artist = new MusicTrackVO.Artist();
            long artistId = node.path("id").asLong(0);
            artist.setId(artistId > 0 ? MusicId.format(P, String.valueOf(artistId)) : "");
            artist.setName(node.path("name").asText(""));
            track.getArtists().add(artist);
        }
        JsonNode albumNode = song.has("al") ? song.path("al") : song.path("album");
        MusicTrackVO.Album album = new MusicTrackVO.Album();
        long albumId = albumNode.path("id").asLong(0);
        album.setId(albumId > 0 ? MusicId.format(P, String.valueOf(albumId)) : "");
        album.setName(albumNode.path("name").asText(""));
        album.setCover(MusicQuality.https(albumNode.path("picUrl").asText("")));
        track.setAlbum(album);
        track.setDurationMs(song.has("dt") ? song.path("dt").asLong(0) : song.path("duration").asLong(0));
        int fee = song.path("fee").asInt(0);
        track.setAccess(fee == 1 ? "vip" : fee == 4 ? "paid" : "free");
        track.setPlayable(fee == 0 || fee == 8 || hasAccount);
        track.setQuality(MusicQuality.cap(maxLevel(song), qualityCap));
        return track;
    }

    public static List<MusicTrackVO> tracks(JsonNode songs, boolean hasAccount, String qualityCap)
    {
        List<MusicTrackVO> out = new ArrayList<>();
        for (JsonNode song : songs)
        {
            if (song.path("id").asLong(0) > 0)
            {
                out.add(track(song, hasAccount, qualityCap));
            }
        }
        return out;
    }

    /** 歌曲本身的最高音质（按 hr/sq/h/m/l 码率推断，不含账号权益）；上游没给时为 null */
    static String maxLevel(JsonNode song)
    {
        if (song.path("hr").path("br").asLong(0) > 0)
        {
            return "hires";
        }
        if (song.path("sq").path("br").asLong(0) > 0)
        {
            return "lossless";
        }
        if (song.path("h").path("br").asLong(0) > 0)
        {
            return "exhigh";
        }
        if (song.path("m").path("br").asLong(0) > 0 || song.path("l").path("br").asLong(0) > 0)
        {
            return "standard";
        }
        return null;
    }

    /** 歌单/榜单/推荐歌单元数据（封面字段名 coverImgUrl 或 picUrl，创建者为对象或字符串） */
    public static MusicPlaylistVO playlist(JsonNode node)
    {
        MusicPlaylistVO playlist = new MusicPlaylistVO();
        playlist.setId(MusicId.format(P, node.path("id").asText()));
        playlist.setName(node.path("name").asText(""));
        String cover = node.path("coverImgUrl").asText("");
        playlist.setCover(MusicQuality.https(cover.isEmpty() ? node.path("picUrl").asText("") : cover));
        playlist.setTrackCount(node.path("trackCount").asInt(0));
        JsonNode creator = node.path("creator");
        String creatorName = creator.isTextual() ? creator.asText() : creator.path("nickname").asText("");
        playlist.setCreator(creatorName.isEmpty() ? null : creatorName);
        playlist.setPlayCount(node.hasNonNull("playCount") ? (long) node.path("playCount").asDouble() : null);
        return playlist;
    }

    public static List<MusicPlaylistVO> playlists(JsonNode nodes)
    {
        List<MusicPlaylistVO> out = new ArrayList<>();
        for (JsonNode node : nodes)
        {
            if (node.path("id").asLong(0) > 0)
            {
                out.add(playlist(node));
            }
        }
        return out;
    }

    /** 解析 yrc 逐字歌词 */
    public static List<LyricsAssembler.WordLine> yrc(String blob)
    {
        List<LyricsAssembler.WordLine> lines = new ArrayList<>();
        if (blob == null || blob.isBlank())
        {
            return lines;
        }
        for (String raw : blob.split("\\n"))
        {
            String line = raw.strip();
            Matcher head = YRC_LINE.matcher(line);
            if (line.isEmpty() || !head.find())
            {
                continue;
            }
            List<LyricsAssembler.Word> words = new ArrayList<>();
            StringBuilder content = new StringBuilder();
            Matcher word = YRC_WORD.matcher(line);
            while (word.find())
            {
                String text = word.group(3);
                words.add(new LyricsAssembler.Word(Long.parseLong(word.group(1)), Long.parseLong(word.group(2)), text));
                content.append(text);
            }
            lines.add(new LyricsAssembler.WordLine(Long.parseLong(head.group(1)), Long.parseLong(head.group(2)),
                    content.toString(), words));
        }
        return lines;
    }
}
