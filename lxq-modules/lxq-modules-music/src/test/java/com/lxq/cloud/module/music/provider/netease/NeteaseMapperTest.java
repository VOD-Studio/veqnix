package com.lxq.cloud.module.music.provider.netease;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.music.provider.LyricsAssembler;
import com.lxq.cloud.module.music.provider.ProviderModels.PlaybackDenial;
import com.lxq.cloud.module.music.provider.ProviderModels.SongUrl;
import com.lxq.cloud.module.music.vo.MusicMembershipVO;
import com.lxq.cloud.module.music.vo.MusicPlaylistVO;
import com.lxq.cloud.module.music.vo.MusicTrackVO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NeteaseMapperTest
{
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void membershipUsesTheLastMusicEntitlementAndKeepsUnknownSeparate() throws Exception
    {
        JsonNode vip = json.readTree("""
                {"userId":42,"associator":{"expireTime":2000},"musicPackage":{"expireTime":3000}}
                """);
        assertEquals(new MusicMembershipVO("42", true, 3000L), NeteaseMapper.membership(vip, 2500));
        assertEquals(new MusicMembershipVO("42", false, 3000L), NeteaseMapper.membership(vip, 3000));
        assertEquals(new MusicMembershipVO(null, false, null),
                NeteaseMapper.membership(json.readTree("{\"associator\":{\"expireTime\":0}}"), 2500));
        assertEquals(new MusicMembershipVO(null, false, null),
                NeteaseMapper.membership(json.readTree("{\"musicPackage\":null,\"associator\":null}"), 2500));
        assertEquals(new MusicMembershipVO(null, true, null),
                NeteaseMapper.membership(json.readTree("{\"vipType\":11}"), 2500));
        assertNull(NeteaseMapper.membership(json.readTree("{}"), 2500).member());
    }

    @Test
    void playbackUsesTrackLevelVipDenialAndAllowsAuthorizedTrack() throws Exception
    {
        SongUrl denied = NeteaseProvider.playbackUrl(json.readTree("""
                {"id":190326,"url":null,"code":-110,"fee":1,"payed":0,"freeTrialInfo":null}
                """));
        assertEquals(PlaybackDenial.VIP_REQUIRED, denied.denial());
        assertNull(denied.url());

        SongUrl entitled = NeteaseProvider.playbackUrl(json.readTree("""
                {"id":190326,"url":"http://music.test/full.mp3","code":200,"fee":1,"freeTrialInfo":null}
                """));
        assertEquals("https://music.test/full.mp3", entitled.url());
        assertFalse(entitled.trial());
        assertNull(entitled.denial());

        SongUrl vipByMessage = NeteaseProvider.playbackUrl(json.readTree("""
                {"url":null,"message":"请购买会员后播放"}
                """));
        assertEquals(PlaybackDenial.VIP_REQUIRED, vipByMessage.denial());
    }

    @Test
    void detailShapeWithQualityAndFee() throws Exception
    {
        JsonNode song = json.readTree("""
                {"id":347230,"name":"海阔天空","dt":326000,"fee":1,
                 "ar":[{"id":11127,"name":"Beyond"}],
                 "al":{"id":34209,"name":"乐与怒","picUrl":"http://p1.music.126.net/a.jpg"},
                 "h":{"br":320000},"sq":{"br":999000},"hr":null}""");
        MusicTrackVO anonymous = NeteaseMapper.track(song, false, "exhigh");
        assertEquals("347230", anonymous.getId(), "网易云保持裸 ID");
        assertEquals(326000, anonymous.getDurationMs());
        assertEquals("vip", anonymous.getAccess());
        assertFalse(anonymous.isPlayable());
        assertEquals("exhigh", anonymous.getQuality(), "音质按站点上限封顶");
        assertEquals("https://p1.music.126.net/a.jpg", anonymous.getAlbum().getCover());
        assertEquals("11127", anonymous.getArtists().get(0).getId());
        assertEquals("34209", anonymous.getAlbum().getId());

        MusicTrackVO bound = NeteaseMapper.track(song, true, "hires");
        assertTrue(bound.isPlayable());
        assertEquals("lossless", bound.getQuality());
    }

    @Test
    void searchShapeUsesFullFieldNames() throws Exception
    {
        JsonNode song = json.readTree("""
                {"id":1,"name":"x","duration":1000,"fee":8,
                 "artists":[{"id":0,"name":"佚名"}],"album":{"id":2,"name":"专辑"}}""");
        MusicTrackVO track = NeteaseMapper.track(song, false, "exhigh");
        assertEquals(1000, track.getDurationMs());
        assertTrue(track.isPlayable(), "fee=8 试听/低音质免费可播");
        assertEquals("", track.getArtists().get(0).getId(), "无效歌手 ID 置空，前端不渲染链接");
        assertEquals("", track.getAlbum().getCover());
        assertNull(track.getQuality());
    }

    @Test
    void paidAndListFiltering() throws Exception
    {
        List<MusicTrackVO> tracks = NeteaseMapper.tracks(json.readTree("[{\"id\":3,\"fee\":4},{\"id\":0},{\"name\":\"x\"}]"),
                false, "exhigh");
        assertEquals(1, tracks.size());
        assertEquals("paid", tracks.get(0).getAccess());
        assertFalse(tracks.get(0).isPlayable());
    }

    @Test
    void playlistShapes() throws Exception
    {
        MusicPlaylistVO detail = NeteaseMapper.playlist(json.readTree("""
                {"id":3778678,"name":"热歌榜","coverImgUrl":"http://x/c.jpg","trackCount":200,
                 "creator":{"userId":1,"nickname":"网易云音乐"},"playCount":1.23456789E8}"""));
        assertEquals("3778678", detail.getId());
        assertEquals("网易云音乐", detail.getCreator());
        assertEquals(123456789L, detail.getPlayCount(), "科学计数法的大播放数");
        assertEquals("https://x/c.jpg", detail.getCover());

        MusicPlaylistVO recommend = NeteaseMapper.playlist(json.readTree(
                "{\"id\":9,\"name\":\"a\",\"picUrl\":\"http://y/p.jpg\",\"trackCount\":3}"));
        assertEquals("https://y/p.jpg", recommend.getCover(), "推荐歌单封面字段为 picUrl");
        assertNull(recommend.getCreator());
    }

    @Test
    void yrcWordLyricParsing()
    {
        List<LyricsAssembler.WordLine> lines = NeteaseMapper.yrc("""
                {"t":0,"c":[{"tx":"作词: "},{"tx":"某人"}]}
                [13010,4780](13010,660,0)从(13670,670,0)不(14340,30,0) (14370,480,0)主
                [17790,1770](17790,170,0)我(17960,450,0)们
                """);
        assertEquals(2, lines.size(), "JSON 署名行不是逐字行");
        assertEquals(13010, lines.get(0).startMs());
        assertEquals(4780, lines.get(0).durationMs());
        assertEquals("从不 主", lines.get(0).content());
        assertEquals(4, lines.get(0).words().size());
        assertEquals(670, lines.get(0).words().get(1).durationMs());
    }
}
