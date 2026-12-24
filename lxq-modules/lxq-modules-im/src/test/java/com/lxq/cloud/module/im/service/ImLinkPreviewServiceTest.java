package com.lxq.cloud.module.im.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.vo.ImLinkPreviewVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ImLinkPreviewServiceTest
{
    private final ImLinkPreviewService service = new ImLinkPreviewService(null, new ObjectMapper());

    @Test
    void rejectsNonHttpSchemesAndInvalidUrls()
    {
        assertThrows(ServiceException.class, () -> ImLinkPreviewService.parseAndValidateUri("javascript:alert(1)"));
        assertThrows(ServiceException.class, () -> ImLinkPreviewService.parseAndValidateUri("file:///etc/passwd"));
        assertThrows(ServiceException.class, () -> ImLinkPreviewService.parseAndValidateUri("   "));
    }

    @Test
    void blocksLoopbackAndPrivateAddresses() throws Exception
    {
        assertTrue(ImLinkPreviewService.isBlockedAddress(InetAddress.getByName("127.0.0.1")));
        assertTrue(ImLinkPreviewService.isBlockedAddress(InetAddress.getByName("10.0.0.1")));
        assertTrue(ImLinkPreviewService.isBlockedAddress(InetAddress.getByName("192.168.1.10")));
        assertTrue(ImLinkPreviewService.isBlockedAddress(InetAddress.getByName("172.16.0.1")));
        assertTrue(ImLinkPreviewService.isBlockedAddress(InetAddress.getByName("169.254.169.254")));
        assertFalse(ImLinkPreviewService.isPublicAddress("localhost"));
        assertFalse(ImLinkPreviewService.isBlockedAddress(InetAddress.getByName("8.8.8.8")));
    }

    @Test
    void resolvesInternalSiteRoutesWithoutOutboundFetch()
    {
        ImLinkPreviewService configured = new ImLinkPreviewService(null, new com.fasterxml.jackson.databind.ObjectMapper(), "https://portal.example");
        ImLinkPreviewVO resume = configured.resolve("https://portal.example/resume/share/abc123", "localhost:18080");
        assertTrue(resume.isResolved());
        assertEquals("简历分享 · 云门户", resume.getTitle());
        assertEquals("portal.example", resume.getDomain());

        ImLinkPreviewVO localForum = service.resolve("http://localhost:18080/forum/99", "localhost:18080");
        assertTrue(localForum.isResolved());
        assertEquals("门户论坛 · 云门户", localForum.getTitle());
        assertEquals("localhost", localForum.getDomain());
    }

    @Test
    void extractsOpenGraphAndHtmlMetadataCleanly()
    {
        String html = """
                <html><head>
                  <title>Fallback &amp; Title</title>
                  <meta property="og:title" content="云门户 &#8212; 简历分享" />
                  <meta name="description" content="查看候选人在线简历与评审摘要" />
                  <meta property="og:site_name" content="云门户" />
                  <meta property="og:image" content="/img/share-cover.png" />
                  <link rel="shortcut icon" href="/favicon.ico" />
                </head><body></body></html>
                """;
        URI uri = URI.create("https://example.com/resume/share/1");
        ImLinkPreviewVO vo = service.parseHtmlMetadata(uri, uri, html);
        assertNotNull(vo);
        assertTrue(vo.isResolved());
        assertEquals("云门户 — 简历分享", vo.getTitle());
        assertEquals("查看候选人在线简历与评审摘要", vo.getDescription());
        assertEquals("云门户", vo.getSiteName());
        assertEquals("example.com", vo.getDomain());
        assertEquals("https://example.com/img/share-cover.png", vo.getImage());
        assertEquals("https://example.com/favicon.ico", vo.getFavicon());
        assertNull(vo.getMusic());
    }

    @Test
    void decodesGzipResponsesAndParsesBilibiliStyleMetadata() throws Exception
    {
        String html = """
                <html><head>
                  <meta data-vue-meta="true" property="og:title" content="文艺复兴！撞！撞！小鹿乱撞！_哔哩哔哩_bilibili">
                  <meta data-vue-meta="true" property="og:description" content="-, 视频播放量 49995、弹幕量 114
                  支持 > 100 万观众观看">
                  <meta data-vue-meta="true" property="og:site_name" content="哔哩哔哩">
                  <meta data-vue-meta="true" itemprop="image" content="http://i1.hdslb.com/bfs/archive/demo.jpg">
                </head><body></body></html>
                """;
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(baos))
        {
            gz.write(html.getBytes(StandardCharsets.UTF_8));
        }
        byte[] decoded = ImLinkPreviewService.readDecodedLimited(new ByteArrayInputStream(baos.toByteArray()), "gzip", 65536);
        String decodedHtml = new String(decoded, StandardCharsets.UTF_8);

        URI uri = URI.create("https://www.bilibili.com/video/BV1KNkfzAEVp/");
        ImLinkPreviewVO vo = service.parseHtmlMetadata(uri, uri, decodedHtml);
        assertNotNull(vo);
        assertTrue(vo.isResolved());
        assertEquals("文艺复兴！撞！撞！小鹿乱撞！_哔哩哔哩_bilibili", vo.getTitle());
        assertTrue(vo.getDescription().contains("视频播放量 49995"));
        assertTrue(vo.getDescription().contains("> 100 万"));
        assertEquals("哔哩哔哩", vo.getSiteName());
        assertEquals("bilibili.com", vo.getDomain());
        assertEquals("https://i1.hdslb.com/bfs/archive/demo.jpg", vo.getImage());
    }

    @Test
    void extractsJsonLdBodyExcerptAndDiscoversOembed()
    {
        String html = """
                <html><head>
                  <link rel="alternate" type="application/json+oembed" href="/oembed?format=json" />
                  <script type="application/ld+json">
                  {
                    "@context": "https://schema.org",
                    "@type": "Article",
                    "headline": "通用 JSON-LD 站点文章标题",
                    "image": ["https://cdn.example.org/hero.jpg"],
                    "publisher": { "name": "科技周刊" }
                  }
                  </script>
                </head><body>
                  <nav><p>首页 分类 归档</p></nav>
                  <article>
                    <p>这是一段正文首段内容摘要，即使网页完全没有写 meta description 也能精准提炼展示。</p>
                  </article>
                </body></html>
                """;
        URI uri = URI.create("https://blog.example.org/posts/universal");
        assertEquals("https://blog.example.org/oembed?format=json", ImLinkPreviewService.discoverOembedEndpoint(uri, html));
        ImLinkPreviewVO vo = service.parseHtmlMetadata(uri, uri, html);
        assertNotNull(vo);
        assertTrue(vo.isResolved());
        assertEquals("通用 JSON-LD 站点文章标题", vo.getTitle());
        assertTrue(vo.getDescription().contains("这是一段正文首段内容摘要"));
        assertEquals("科技周刊", vo.getSiteName());
        assertEquals("https://cdn.example.org/hero.jpg", vo.getImage());
    }

    @Test
    void retainsOriginalNeteaseShareAndRecognizesTheRedirectedTrack()
    {
        URI shortUrl = URI.create("https://163cn.tv/example");
        URI songUrl = URI.create("https://music.163.com/#/song?id=27808770&from=share");
        String html = """
                <title>넘버나인 (No.9)</title>
                <meta property="og:music:artist" content="T-ara" />
                <meta property="music:duration" content="228" />
                """;
        ImLinkPreviewVO vo = service.parseHtmlMetadata(shortUrl, songUrl, html);

        assertEquals(shortUrl.toString(), vo.getUrl());
        assertEquals("넘버나인 (No.9)", vo.getTitle());
        assertEquals("netease", vo.getMusic().provider());
        assertEquals("27808770", vo.getMusic().trackId());
        assertNull(vo.getMusic().embedUrl());
        assertEquals("T-ara", vo.getMusic().artist());
        assertEquals(228, vo.getMusic().durationSeconds());
        assertNull(ImMusicLinkPreview.fromShareUrl(URI.create("https://music.163.com/playlist?id=27808770")));
        assertNull(ImMusicLinkPreview.fromShareUrl(URI.create("https://music.163.com.example.org/song?id=27808770")));
    }

    @Test
    void acceptsOnlyPlausibleDurationFromTheNeteaseTrackPage()
    {
        URI songUrl = URI.create("https://music.163.com/song?id=27808770");
        String html = """
                <title>歌曲</title>
                <meta property="og:music:artist" content="Singer &amp; Band" />
                <meta property="music:duration" content="99999999999" />
                """;
        ImLinkPreviewVO.Music music = service.parseHtmlMetadata(songUrl, songUrl, html).getMusic();
        assertEquals("Singer & Band", music.artist());
        assertNull(music.durationSeconds());

        URI redirectedUrl = URI.create("https://example.org/song?id=27808770");
        music = service.parseHtmlMetadata(songUrl, redirectedUrl, html.replace("99999999999", "228")).getMusic();
        assertEquals("27808770", music.trackId());
        assertNull(music.artist());
        assertNull(music.durationSeconds());
    }

    @Test
    void buildsPlayerUrlsOnlyForSupportedTrackPages()
    {
        URI spotify = URI.create("https://open.spotify.com/intl-zh/track/4cOdK2wGLETKBW3PvgPWqT?si=shared");
        assertEquals("https://open.spotify.com/embed/track/4cOdK2wGLETKBW3PvgPWqT", ImMusicLinkPreview.fromShareUrl(spotify).embedUrl());

        URI apple = URI.create("https://music.apple.com/us/album/lover/1468058165?i=1468058171&ls=1");
        assertEquals("https://embed.music.apple.com/us/album/lover/1468058165?i=1468058171", ImMusicLinkPreview.fromShareUrl(apple).embedUrl());

        URI soundcloud = URI.create("https://soundcloud.com/forss/flickermood?utm_source=clipboard");
        assertTrue(ImMusicLinkPreview.fromShareUrl(soundcloud).embedUrl()
                .startsWith("https://w.soundcloud.com/player/?url=https%3A%2F%2Fsoundcloud.com%2Fforss%2Fflickermood&"));
        assertNull(ImMusicLinkPreview.fromShareUrl(URI.create("https://soundcloud.com/forss/likes")));
        assertNull(ImMusicLinkPreview.fromShareUrl(URI.create("https://open.spotify.com.example.org/track/4cOdK2wGLETKBW3PvgPWqT")));
    }

    @Test
    void resolvesQqTrackMidToNumericIdFromQqPageData()
    {
        URI share = URI.create("https://y.qq.com/n/ryqq_v2/songDetail/001AR7cQ0kFNyr");
        String html = """
                <head><title>QQ音乐</title></head>
                <script>window.__INITIAL_DATA__ = {"detail":{"id":579904367,"title":"最好不过一杯酒 (伴奏)",
                  "singer":[{"name":"卢润泽"}],"picurl":"/music/cover.jpg"}};window.__SSR_ERROR__=false;</script>
                """;
        ImLinkPreviewVO vo = service.parseHtmlMetadata(share, share, html);

        assertEquals("最好不过一杯酒 (伴奏)", vo.getTitle());
        assertEquals("卢润泽", vo.getDescription());
        assertEquals("https://y.qq.com/music/cover.jpg", vo.getImage());
        assertEquals("qq", vo.getMusic().provider());
        assertEquals("https://i.y.qq.com/n2/m/outchain/player/index.html?songid=579904367&songtype=0", vo.getMusic().embedUrl());
        URI otherSite = URI.create("https://example.com/n/ryqq_v2/songDetail/001AR7cQ0kFNyr");
        assertNull(service.parseHtmlMetadata(otherSite, otherSite, html).getMusic());
    }

    @Test
    void resolvesRedirectedAudioFromHeadersWithoutReadingTheAudioBody() throws Exception
    {
        HttpClient client = mock(HttpClient.class);
        URI audioUrl = URI.create("https://1.1.1.1/track");
        AtomicBoolean audioBodyClosed = new AtomicBoolean();
        InputStream audioBody = new InputStream()
        {
            @Override
            public int read()
            {
                return fail("链接预览不读取音频文件内容");
            }

            @Override
            public void close()
            {
                audioBodyClosed.set(true);
            }
        };
        HttpResponse<InputStream> redirect = response(302, Map.of("Location", List.of(audioUrl.toString())), InputStream.nullInputStream());
        HttpResponse<InputStream> audio = response(200, Map.of("Content-Type", List.of("Audio/MPEG; charset=binary")), audioBody);
        when(client.<InputStream>send(any(HttpRequest.class), any())).thenReturn(redirect).thenReturn(audio);

        ImLinkPreviewService mockedService = new ImLinkPreviewService(null, new ObjectMapper(), client);
        String shareUrl = "https://8.8.8.8/link";
        ImLinkPreviewVO vo = mockedService.resolve(shareUrl, "localhost:18080");

        assertTrue(vo.isResolved());
        assertTrue(audioBodyClosed.get());
        assertEquals("audio", vo.getMusic().provider());
        assertEquals(audioUrl.toString(), vo.getCanonicalUrl());
        assertEquals(shareUrl, vo.getMusic().audioUrl());
        verify(client, times(2)).send(any(HttpRequest.class), any());
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<InputStream> response(int status, Map<String, List<String>> headers, InputStream body)
    {
        HttpResponse<InputStream> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.headers()).thenReturn(HttpHeaders.of(headers, (name, value) -> true));
        when(response.body()).thenReturn(body);
        return response;
    }
}
