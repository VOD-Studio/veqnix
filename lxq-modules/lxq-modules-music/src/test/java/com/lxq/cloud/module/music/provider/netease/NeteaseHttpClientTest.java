package com.lxq.cloud.module.music.provider.netease;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.music.config.MusicProperties;
import com.lxq.cloud.module.music.provider.MusicProviderException;
import com.lxq.cloud.module.music.provider.MusicProviderException.Reason;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NeteaseHttpClientTest
{
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void rememberMeAlwaysPresent()
    {
        assertEquals("__remember_me=true", NeteaseHttpClient.withRememberMe(null));
        assertEquals("MUSIC_U=a; __remember_me=true", NeteaseHttpClient.withRememberMe("MUSIC_U=a"));
        assertEquals("__remember_me=true; x=1", NeteaseHttpClient.withRememberMe("__remember_me=true; x=1"));
    }

    @Test
    void setCookieHeadersMergedAndAttributesDropped()
    {
        assertEquals("MUSIC_U=new; __csrf=c",
                NeteaseHttpClient.extractSetCookie(List.of("MUSIC_U=old; Path=/", "__csrf=c; HttpOnly", "MUSIC_U=new; Max-Age=1")));
        assertEquals("", NeteaseHttpClient.extractSetCookie(List.of()));
    }

    @Test
    void refreshMergeKeepsUnchangedItems()
    {
        assertEquals("MUSIC_U=new; __csrf=c; NMTID=n",
                NeteaseHttpClient.mergeCookies("MUSIC_U=old; __csrf=c", "MUSIC_U=new; NMTID=n"));
        assertEquals("a=1", NeteaseHttpClient.mergeCookies("a=1", ""));
        assertEquals("c", NeteaseHttpClient.cookieValue("MUSIC_U=x; __csrf=c", "__csrf"));
        assertNull(NeteaseHttpClient.cookieValue("MUSIC_U=x", "__csrf"));
    }

    @Test
    void businessCodesClassified() throws Exception
    {
        assertReason(Reason.UNAUTHORIZED, "{\"code\":301}");
        assertReason(Reason.UNAUTHORIZED, "{\"code\":-462}");
        assertReason(Reason.NOT_FOUND, "{\"code\":404}");
        assertReason(Reason.RATE_LIMITED, "{\"code\":460}");
        assertReason(Reason.UPSTREAM, "{\"code\":-1}");
        for (String ok : new String[] { "{\"code\":200}", "{\"code\":801}", "{\"code\":803}", "{\"data\":[]}", "[]" })
        {
            assertDoesNotThrow(() -> NeteaseHttpClient.checkBusinessCode(json.readTree(ok)), ok);
        }
    }

    @Test
    void shareLinkParsing()
    {
        NeteaseProvider provider = new NeteaseProvider(new MusicProperties(), json);
        assertEquals("3778678", provider.parsePlaylistInput(" 3778678 "));
        assertEquals("3778678", provider.parsePlaylistInput("https://music.163.com/playlist?id=3778678&userid=1"));
        assertEquals("3778678", provider.parsePlaylistInput("https://music.163.com/#/playlist?id=3778678"));
        assertEquals("3778678", provider.parsePlaylistInput("https://y.music.163.com/m/playlist/3778678"));
        assertNull(provider.parsePlaylistInput("abc"));
        assertNull(provider.parsePlaylistInput("0"));
    }

    // ============ HTTP 层：状态码归类 / 重试 / 熔断 ============

    /** 起一个本地 HTTP 服务，固定返回给定状态码与响应体，返回请求计数 */
    private record Stub(HttpServer server, AtomicInteger hits, NeteaseHttpClient client) implements AutoCloseable
    {
        @Override
        public void close()
        {
            server.stop(0);
        }
    }

    private Stub stub(int status, String body) throws Exception
    {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            if (status == 302)
            {
                exchange.getResponseHeaders().add("Location", "https://music.163.com/#/login");
            }
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0)
            {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        return new Stub(server, hits, new NeteaseHttpClient(json, 3, "", base));
    }

    private static MusicProviderException call(NeteaseHttpClient client)
    {
        return assertThrows(MusicProviderException.class, () -> client.get("/api/x", Map.of(), "MUSIC_U=a"));
    }

    @Test
    void httpRedirectIsNotTreatedAsExpiredLogin() throws Exception
    {
        try (Stub stub = stub(302, ""))
        {
            MusicProviderException e = call(stub.client());
            assertEquals(Reason.INVALID_RESPONSE, e.getReason(), "302 不能判定凭据失效（会把正常账号落库标记为失效）");
            assertEquals(1, stub.hits().get(), "非临时故障不重试");
        }
        try (Stub stub = stub(401, ""))
        {
            assertEquals(Reason.UNAUTHORIZED, call(stub.client()).getReason());
        }
    }

    @Test
    void rateLimitIsNotRetriedNorCountedTowardsBreaker() throws Exception
    {
        try (Stub stub = stub(200, "{\"code\":460}"))
        {
            for (int i = 0; i < 6; i++)
            {
                assertEquals(Reason.RATE_LIMITED, call(stub.client()).getReason());
            }
            assertEquals(6, stub.hits().get(), "限流不在请求内立即重试");
            assertFalse(stub.client().circuitOpen(), "上游可达，限流不应触发熔断");
        }
    }

    @Test
    void upstreamFailuresAreRetried() throws Exception
    {
        try (Stub stub = stub(503, ""))
        {
            assertEquals(Reason.UPSTREAM, call(stub.client()).getReason());
            assertEquals(3, stub.hits().get(), "5xx 退避重试 2 次");
        }
    }

    private void assertReason(Reason reason, String body) throws Exception
    {
        MusicProviderException e = assertThrows(MusicProviderException.class,
                () -> NeteaseHttpClient.checkBusinessCode(json.readTree(body)));
        assertEquals(reason, e.getReason(), body);
    }
}
