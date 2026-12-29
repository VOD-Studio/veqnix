package com.lxq.cloud.module.music.provider.netease;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.music.config.MusicProperties;
import com.lxq.cloud.module.music.provider.LyricsAssembler;
import com.lxq.cloud.module.music.provider.MusicCapability;
import com.lxq.cloud.module.music.provider.MusicCredential;
import com.lxq.cloud.module.music.provider.MusicId;
import com.lxq.cloud.module.music.provider.MusicProvider;
import com.lxq.cloud.module.music.provider.MusicProviderException;
import com.lxq.cloud.module.music.provider.MusicProviderException.Reason;
import com.lxq.cloud.module.music.provider.MusicQuality;
import com.lxq.cloud.module.music.provider.ProviderModels.HotKeyword;
import com.lxq.cloud.module.music.provider.ProviderModels.Page;
import com.lxq.cloud.module.music.provider.ProviderModels.PlaybackDenial;
import com.lxq.cloud.module.music.provider.ProviderModels.PlaylistFilter;
import com.lxq.cloud.module.music.provider.ProviderModels.Profile;
import com.lxq.cloud.module.music.provider.ProviderModels.QrCheck;
import com.lxq.cloud.module.music.provider.ProviderModels.QrStatus;
import com.lxq.cloud.module.music.provider.ProviderModels.QrTicket;
import com.lxq.cloud.module.music.provider.ProviderModels.SongUrl;
import com.lxq.cloud.module.music.vo.MusicLyricsVO;
import com.lxq.cloud.module.music.vo.MusicMembershipVO;
import com.lxq.cloud.module.music.vo.MusicPlaylistVO;
import com.lxq.cloud.module.music.vo.MusicTrackVO;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 网易云音乐来源（自研客户端，接口路径/参数/加密方式与 kite 已验证的实现一致）。
 *
 * <p>凭据即网易云 cookie（含 MUSIC_U/__csrf）。匿名可用：搜索/联想/热搜/歌单/单曲/直链/歌词/推荐/新歌/榜单/专辑/歌手；
 * 需登录：每日推荐歌曲与歌单、私人 FM、我的歌单、喜欢列表与红心。</p>
 *
 * @author lxq
 */
@Component
public class NeteaseProvider implements MusicProvider
{
    private static final Pattern NUMERIC_ID = Pattern.compile("\\d{1,18}");

    private static final Pattern SHARE_LINK_ID = Pattern.compile("(?:[?&]id=|/playlist/)(\\d{1,18})");

    /** 歌曲详情批量上限（上游单次最多 1000，取 500 留余量） */
    private static final int DETAIL_BATCH = 500;

    private static final int MAX_PLAYLIST_TRACKS = 1000;

    private static final long HEALTH_TTL_MS = 60_000;

    private static final Set<MusicCapability> CAPABILITIES = EnumSet.allOf(MusicCapability.class);

    private final NeteaseHttpClient client;

    private final MusicProperties properties;

    private volatile String healthCache = "UNKNOWN";

    private volatile long healthCheckedAt;

    public NeteaseProvider(MusicProperties properties, ObjectMapper objectMapper)
    {
        MusicProperties.Provider config = properties.provider(MusicId.NETEASE);
        this.client = new NeteaseHttpClient(objectMapper, config.getTimeoutSeconds(), config.getProxy());
        this.properties = properties;
    }

    @Override
    public String code()
    {
        return MusicId.NETEASE;
    }

    @Override
    public String displayName()
    {
        return "网易云音乐";
    }

    @Override
    public Set<MusicCapability> capabilities()
    {
        return CAPABILITIES;
    }

    /** 纯数字 ID 或 music.163.com 分享链接（…/playlist?id=123、#/playlist?id=123、/playlist/123） */
    @Override
    public String parsePlaylistInput(String input)
    {
        String value = input == null ? "" : input.strip();
        java.util.regex.Matcher matcher = SHARE_LINK_ID.matcher(value);
        String digits = matcher.find() ? matcher.group(1) : NUMERIC_ID.matcher(value).matches() ? value : null;
        return digits == null || Long.parseLong(digits) <= 0 ? null : String.valueOf(Long.parseLong(digits));
    }

    @Override
    public String health()
    {
        if (client.circuitOpen())
        {
            return "DEGRADED";
        }
        long now = System.currentTimeMillis();
        if (now - healthCheckedAt > HEALTH_TTL_MS)
        {
            try
            {
                client.get("/api/search/suggest/web", Map.of("s", "a"), null);
                healthCache = "SERVING";
            }
            catch (MusicProviderException e)
            {
                healthCache = e.isRetryable() ? "UNREACHABLE" : "SERVING";
            }
            healthCheckedAt = now;
        }
        return healthCache;
    }

    // ============ 匿名 ============

    @Override
    public Page<MusicTrackVO> searchSongs(String keyword, int limit, int offset, MusicCredential credential)
    {
        JsonNode result = client.get("/api/search/get", searchParams(keyword, 1, limit, offset), cookie(credential))
                .body().path("result");
        List<MusicTrackVO> tracks = NeteaseMapper.tracks(result.path("songs"), loggedIn(credential), cap());
        // 搜索摘要常常只有专辑名。按整页批量补封面，不改搜索顺序、权限或总数。
        Map<String, String> covers = new LinkedHashMap<>();
        List<Long> missing = tracks.stream().filter(t -> t.getAlbum().getCover().isBlank())
                .map(MusicTrackVO::getId).filter(id -> id.matches("[0-9]{1,18}"))
                .distinct().map(Long::valueOf).toList();
        try
        {
            songDetails(missing, credential).forEach(t -> covers.put(t.getId(), t.getAlbum().getCover()));
            tracks.stream().filter(t -> covers.containsKey(t.getId()))
                    .forEach(t -> t.getAlbum().setCover(covers.get(t.getId())));
        }
        catch (MusicProviderException ignored)
        {
            // 详情服务暂时不可用时仍返回可分享的搜索结果。
        }
        return new Page<>(tracks, result.path("songCount").asInt(0));
    }

    @Override
    public Page<MusicPlaylistVO> searchPlaylists(String keyword, int limit, int offset, MusicCredential credential)
    {
        JsonNode result = client.get("/api/search/get", searchParams(keyword, 1000, limit, offset), cookie(credential))
                .body().path("result");
        return new Page<>(NeteaseMapper.playlists(result.path("playlists")), result.path("playlistCount").asInt(0));
    }

    @Override
    public List<String> suggest(String keyword)
    {
        JsonNode result = client.get("/api/search/suggest/web", Map.of("s", keyword), null).body().path("result");
        Set<String> words = new LinkedHashSet<>();
        for (String group : List.of("songs", "artists", "playlists", "albums"))
        {
            for (JsonNode node : result.path(group))
            {
                String name = node.path("name").asText("").strip();
                if (!name.isEmpty())
                {
                    words.add(name);
                }
            }
        }
        return words.stream().limit(10).toList();
    }

    @Override
    public List<HotKeyword> hotKeywords()
    {
        List<HotKeyword> list = new ArrayList<>();
        for (JsonNode node : client.get("/api/hotsearchlist/get", Map.of(), null).body().path("data"))
        {
            String word = node.path("searchWord").asText("");
            if (!word.isEmpty())
            {
                list.add(new HotKeyword(word, node.path("score").asLong(0)));
            }
        }
        return list;
    }

    /** 元数据与全部曲目 ID 一次取回（n=1 只带 1 首内嵌曲目），曲目详情按 ID 批量补齐，保持歌单原顺序 */
    @Override
    public MusicPlaylistVO playlist(String playlistId, int limit, MusicCredential credential)
    {
        String id = numeric(playlistId);
        JsonNode detail = client.weapi("/weapi/v6/playlist/detail", Map.of("id", id, "n", 1, "s", 0), cookie(credential))
                .body().path("playlist");
        if (detail.path("id").asLong(0) <= 0)
        {
            throw new MusicProviderException(Reason.NOT_FOUND, "歌单不存在");
        }
        MusicPlaylistVO playlist = NeteaseMapper.playlist(detail);
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : detail.path("trackIds"))
        {
            ids.add(node.path("id").asLong());
        }
        int count = Math.min(ids.size(), Math.max(0, Math.min(limit, MAX_PLAYLIST_TRACKS)));
        return playlist.withTracks(songDetails(ids.subList(0, count), credential));
    }

    @Override
    public MusicTrackVO song(String songId, MusicCredential credential)
    {
        List<MusicTrackVO> songs = songDetails(List.of(Long.parseLong(numeric(songId))), credential);
        if (songs.isEmpty())
        {
            throw new MusicProviderException(Reason.NOT_FOUND, "歌曲不存在");
        }
        return songs.get(0);
    }

    @Override
    public SongUrl songUrl(String songId, String quality, MusicCredential credential)
    {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("ids", "[" + numeric(songId) + "]");
        params.put("level", MusicQuality.normalize(quality));
        params.put("encodeType", "flac");
        JsonNode data = client.eapi("/eapi/song/enhance/player/url/v1", params, cookie(credential), true)
                .body().path("data").path(0);
        return playbackUrl(data);
    }

    static SongUrl playbackUrl(JsonNode data)
    {
        String url = data.path("url").asText("");
        if (url.isEmpty())
        {
            int code = data.path("code").asInt(0);
            if (code == 301 || code == -462)
            {
                throw new MusicProviderException(Reason.UNAUTHORIZED, "曲目播放登录失效 code=" + code);
            }
            return SongUrl.unplayable(playbackDenial(data, code));
        }
        JsonNode trial = data.path("freeTrialInfo");
        boolean isTrial = trial.isObject();
        return new SongUrl(MusicQuality.https(url), isTrial, isTrial ? trial.path("start").asLong(0) : 0,
                isTrial ? trial.path("end").asLong(0) : 0);
    }

    private static PlaybackDenial playbackDenial(JsonNode data, int code)
    {
        String message = data.path("message").asText("").toLowerCase(Locale.ROOT);
        if (message.contains("地区") || message.contains("地域") || message.contains("region"))
        {
            return PlaybackDenial.REGION_RESTRICTED;
        }
        if (message.contains("版权") || message.contains("copyright"))
        {
            return PlaybackDenial.COPYRIGHT_RESTRICTED;
        }
        int fee = data.path("fee").asInt(0);
        if (code == -110)
        {
            if (fee == 1) return PlaybackDenial.VIP_REQUIRED;
            if (fee == 4) return PlaybackDenial.PURCHASE_REQUIRED;
        }
        if (message.contains("会员") || message.contains("vip"))
        {
            return PlaybackDenial.VIP_REQUIRED;
        }
        if (message.contains("购买"))
        {
            return PlaybackDenial.PURCHASE_REQUIRED;
        }
        return null;
    }

    /** 逐行歌词必取；逐字歌词与副歌是增强信息，取不到就降级并标记 partial（上层据此缩短缓存） */
    @Override
    public MusicLyricsVO lyrics(String songId)
    {
        String id = numeric(songId);
        JsonNode lrc = client.weapi("/weapi/song/lyric", Map.of("id", id, "lv", -1, "kv", -1, "tv", -1), null).body();
        boolean partial = false;
        JsonNode word = null;
        try
        {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("id", Long.parseLong(id));
            params.put("cp", false);
            for (String key : List.of("tv", "lv", "rv", "kv", "yv", "ytv", "yrv"))
            {
                params.put(key, 0);
            }
            word = client.eapi("/eapi/song/lyric/v1", params, null, false).body();
        }
        catch (MusicProviderException e)
        {
            partial = e.isRetryable();
        }
        List<LyricsAssembler.Chorus> chorus = new ArrayList<>();
        try
        {
            for (JsonNode seg : client.eapi("/eapi/song/chorus", Map.of("ids", "[" + id + "]"), null, false).body().path("data"))
            {
                chorus.add(new LyricsAssembler.Chorus(seg.path("startTime").asLong(0), seg.path("endTime").asLong(0)));
            }
        }
        catch (MusicProviderException e)
        {
            partial = partial || e.isRetryable();
        }
        MusicLyricsVO lyrics = LyricsAssembler.assemble(new LyricsAssembler.Source(
                lrc.path("lrc").path("lyric").asText(""),
                lrc.path("tlyric").path("lyric").asText(""),
                lrc.path("romalrc").path("lyric").asText(""),
                word == null ? List.of() : NeteaseMapper.yrc(word.path("yrc").path("lyric").asText("")),
                word == null ? List.of() : NeteaseMapper.yrc(word.path("ytlrc").path("lyric").asText("")),
                word == null ? List.of() : NeteaseMapper.yrc(word.path("yromalrc").path("lyric").asText("")),
                chorus));
        lyrics.setPartial(partial);
        return lyrics;
    }

    @Override
    public List<MusicPlaylistVO> recommendPlaylists(int limit)
    {
        return NeteaseMapper.playlists(client.weapi("/weapi/personalized/playlist",
                Map.of("limit", limit, "total", true, "n", 1000), null).body().path("result"));
    }

    @Override
    public List<MusicTrackVO> newSongs(int limit, MusicCredential credential)
    {
        List<MusicTrackVO> out = new ArrayList<>();
        JsonNode result = client.weapi("/weapi/personalized/newsong",
                Map.of("type", "recommend", "limit", limit, "areaId", 0), cookie(credential)).body().path("result");
        for (JsonNode item : result)
        {
            JsonNode song = item.path("song");
            if (song.path("id").asLong(0) <= 0)
            {
                continue;
            }
            MusicTrackVO track = NeteaseMapper.track(song, loggedIn(credential), cap());
            if (track.getAlbum().getCover().isEmpty())
            {
                track.getAlbum().setCover(MusicQuality.https(item.path("picUrl").asText("")));
            }
            out.add(track);
        }
        return out;
    }

    @Override
    public List<MusicPlaylistVO> toplists()
    {
        List<MusicPlaylistVO> out = new ArrayList<>();
        for (JsonNode node : client.weapi("/weapi/toplist", Map.of(), null).body().path("list"))
        {
            MusicPlaylistVO playlist = NeteaseMapper.playlist(node);
            String frequency = node.path("updateFrequency").asText("");
            playlist.setCreator(frequency.isEmpty() ? null : frequency);
            out.add(playlist);
        }
        return out;
    }

    @Override
    public MusicPlaylistVO album(String albumId, MusicCredential credential)
    {
        JsonNode body = client.weapi("/weapi/v1/album/" + numeric(albumId), Map.of(), cookie(credential)).body();
        JsonNode album = body.path("album");
        if (album.path("id").asLong(0) <= 0)
        {
            throw new MusicProviderException(Reason.NOT_FOUND, "专辑不存在");
        }
        MusicPlaylistVO vo = new MusicPlaylistVO();
        vo.setId(MusicId.format(code(), album.path("id").asText()));
        vo.setName(album.path("name").asText(""));
        vo.setCover(MusicQuality.https(album.path("picUrl").asText("")));
        List<String> artists = new ArrayList<>();
        album.path("artists").forEach(a -> artists.add(a.path("name").asText("")));
        vo.setCreator(String.join(" / ", artists));
        List<MusicTrackVO> tracks = NeteaseMapper.tracks(body.path("songs"), loggedIn(credential), cap());
        tracks.stream().filter(t -> t.getAlbum().getCover().isEmpty()).forEach(t -> t.getAlbum().setCover(vo.getCover()));
        vo.setTrackCount(tracks.size());
        return vo.withTracks(tracks);
    }

    @Override
    public List<MusicTrackVO> artistTopSongs(String artistId, MusicCredential credential)
    {
        return NeteaseMapper.tracks(client.weapi("/weapi/artist/top/song", Map.of("id", numeric(artistId)),
                cookie(credential)).body().path("songs"), loggedIn(credential), cap());
    }

    // ============ 账号 ============

    @Override
    public QrTicket createQrLogin()
    {
        String key = client.weapi("/weapi/login/qrcode/unikey", Map.of("type", 1), null).body().path("unikey").asText("");
        if (key.isEmpty())
        {
            throw new MusicProviderException(Reason.INVALID_RESPONSE, "获取二维码 key 失败");
        }
        return new QrTicket(key, "https://music.163.com/login?codekey=" + key);
    }

    @Override
    public QrCheck checkQrLogin(String key)
    {
        NeteaseHttpClient.Response response = client.weapi("/weapi/login/qrcode/client/login",
                Map.of("key", key, "type", 1), null);
        int code = response.body().path("code").asInt(0);
        String message = response.body().path("message").asText("");
        return switch (code)
        {
            case 801 -> new QrCheck(QrStatus.WAITING, message, null, null);
            case 802 -> new QrCheck(QrStatus.SCANNED, message, null, null);
            case 803 -> confirmed(response, message);
            default -> new QrCheck(QrStatus.EXPIRED, message, null, null);
        };
    }

    private QrCheck confirmed(NeteaseHttpClient.Response response, String message)
    {
        if (response.setCookie().isEmpty())
        {
            throw new MusicProviderException(Reason.INVALID_RESPONSE, "扫码登录已确认但未返回凭据");
        }
        MusicCredential credential = new MusicCredential(response.setCookie());
        // 确认响应未附资料时用本次登录的新 cookie 补查，绝不沿用旧账号
        Profile profile = inlineProfile(response.body());
        if (profile == null)
        {
            profile = profile(credential);
        }
        return new QrCheck(QrStatus.CONFIRMED, message, credential, profile);
    }

    @Override
    public MusicMembershipVO membership(MusicCredential credential)
    {
        requireLogin(credential);
        JsonNode body = client.eapi("/eapi/music-vip-membership/client/vip/info", Map.of(), cookie(credential), false).body();
        if (body.path("code").asInt() != 200)
        {
            throw new MusicProviderException(Reason.INVALID_RESPONSE, "无法读取音乐会员信息");
        }
        return NeteaseMapper.membership(body.path("data"), System.currentTimeMillis());
    }

    @Override
    public Profile profile(MusicCredential credential)
    {
        requireLogin(credential);
        Profile profile = inlineProfile(client.weapi("/weapi/w/nuser/account/get", Map.of(), cookie(credential)).body());
        if (profile == null)
        {
            throw new MusicProviderException(Reason.UNAUTHORIZED, "网易云登录已失效");
        }
        return profile;
    }

    private static Profile inlineProfile(JsonNode body)
    {
        long accountId = body.path("account").path("id").asLong(0);
        if (accountId <= 0)
        {
            return null;
        }
        JsonNode profile = body.path("profile");
        return new Profile(String.valueOf(accountId), profile.path("nickname").asText(""),
                MusicQuality.https(profile.path("avatarUrl").asText("")));
    }

    @Override
    public MusicCredential refresh(MusicCredential credential)
    {
        requireLogin(credential);
        NeteaseHttpClient.Response response = client.weapi("/weapi/login/token/refresh", Map.of(), cookie(credential));
        return new MusicCredential(NeteaseHttpClient.mergeCookies(credential.value(), response.setCookie()));
    }

    @Override
    public void logout(MusicCredential credential)
    {
        if (!credential.anonymous())
        {
            client.weapi("/weapi/logout", Map.of(), cookie(credential));
        }
    }

    // ============ 需登录 ============

    @Override
    public List<MusicTrackVO> dailySongs(MusicCredential credential)
    {
        requireLogin(credential);
        return NeteaseMapper.tracks(client.weapi("/weapi/v3/discovery/recommend/songs",
                Map.of("limit", 30, "offset", 0, "total", true, "n", 1000), cookie(credential))
                .body().path("data").path("dailySongs"), true, cap());
    }

    @Override
    public List<MusicPlaylistVO> dailyPlaylists(MusicCredential credential)
    {
        requireLogin(credential);
        return NeteaseMapper.playlists(client.weapi("/weapi/v1/discovery/recommend/resource", Map.of(),
                cookie(credential)).body().path("recommend"));
    }

    @Override
    public List<MusicTrackVO> personalFm(MusicCredential credential)
    {
        requireLogin(credential);
        return NeteaseMapper.tracks(client.weapi("/weapi/v1/radio/get", Map.of(), cookie(credential)).body().path("data"),
                true, cap());
    }

    /** 上游按页返回创建+收藏的全部歌单，取全后按创建者过滤再切片（最多 5 页 × 1000） */
    @Override
    public Page<MusicPlaylistVO> userPlaylists(String userId, PlaylistFilter filter, int limit, int offset,
            MusicCredential credential)
    {
        requireLogin(credential);
        String uid = numeric(userId);
        List<MusicPlaylistVO> matched = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (int page = 0; page < 5; page++)
        {
            JsonNode body = client.weapi("/weapi/user/playlist",
                    Map.of("uid", uid, "limit", 1000, "offset", page * 1000), cookie(credential)).body();
            int added = 0;
            for (JsonNode node : body.path("playlist"))
            {
                MusicPlaylistVO playlist = NeteaseMapper.playlist(node);
                if (!seen.add(playlist.getId()))
                {
                    continue;
                }
                added++;
                boolean created = uid.equals(node.path("creator").path("userId").asText());
                if (filter == PlaylistFilter.ALL || (filter == PlaylistFilter.CREATED) == created)
                {
                    matched.add(playlist);
                }
            }
            if (!body.path("more").asBoolean(false) || added == 0)
            {
                break;
            }
        }
        int from = Math.min(Math.max(0, offset), matched.size());
        int to = Math.min(from + Math.max(1, limit), matched.size());
        return new Page<>(matched.subList(from, to), matched.size());
    }

    @Override
    public List<String> likedSongIds(String userId, MusicCredential credential)
    {
        requireLogin(credential);
        List<String> ids = new ArrayList<>();
        client.eapi("/eapi/song/like/get", Map.of("uid", Long.parseLong(numeric(userId))), cookie(credential), false)
                .body().path("ids").forEach(node -> ids.add(node.asText()));
        return ids;
    }

    @Override
    public boolean like(String songId, boolean like, MusicCredential credential)
    {
        requireLogin(credential);
        client.weapi("/weapi/radio/like",
                Map.of("alg", "itembased", "trackId", numeric(songId), "like", like, "time", "3"), cookie(credential));
        return like;
    }

    // ============ 内部 ============

    /** 批量歌曲详情，按入参顺序返回（下架的歌被跳过） */
    private List<MusicTrackVO> songDetails(List<Long> ids, MusicCredential credential)
    {
        List<MusicTrackVO> out = new ArrayList<>();
        for (int from = 0; from < ids.size(); from += DETAIL_BATCH)
        {
            List<Long> batch = ids.subList(from, Math.min(from + DETAIL_BATCH, ids.size()));
            StringBuilder c = new StringBuilder("[");
            for (int i = 0; i < batch.size(); i++)
            {
                c.append(i == 0 ? "" : ",").append("{\"id\":").append(batch.get(i)).append('}');
            }
            c.append(']');
            JsonNode songs = client.weapi("/weapi/v3/song/detail", Map.of("c", c.toString()), cookie(credential))
                    .body().path("songs");
            Map<String, MusicTrackVO> byId = new LinkedHashMap<>();
            NeteaseMapper.tracks(songs, loggedIn(credential), cap()).forEach(t -> byId.put(t.getId(), t));
            for (Long id : batch)
            {
                MusicTrackVO track = byId.get(String.valueOf(id));
                if (track != null)
                {
                    out.add(track);
                }
            }
        }
        return out;
    }

    private static Map<String, Object> searchParams(String keyword, int type, int limit, int offset)
    {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("s", keyword);
        params.put("type", type);
        params.put("limit", limit);
        params.put("offset", offset);
        return params;
    }

    private String cap()
    {
        return MusicQuality.normalize(properties.getQuality());
    }

    private static boolean loggedIn(MusicCredential credential)
    {
        return credential != null && !credential.anonymous();
    }

    private static String cookie(MusicCredential credential)
    {
        return loggedIn(credential) ? credential.value() : null;
    }

    private static void requireLogin(MusicCredential credential)
    {
        if (!loggedIn(credential))
        {
            throw new MusicProviderException(Reason.UNAUTHORIZED, "需要登录网易云账号");
        }
    }

    private static String numeric(String id)
    {
        if (id == null || !NUMERIC_ID.matcher(id).matches())
        {
            throw new MusicProviderException(Reason.NOT_FOUND, "网易云 ID 不合法");
        }
        return id;
    }
}
