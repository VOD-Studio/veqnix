package com.lxq.auth.social;

import com.lxq.common.core.exception.ServiceException;
import com.lxq.system.api.domain.SocialIdentity;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GoogleLoginProviderTest
{
    private static final String SITE = "https://example.org";
    private static final String PATH = "/auth/social/google/callback";
    private static final String CLIENT = "preview-" + UUID.randomUUID() + ".apps.googleusercontent.com";

    private GoogleLoginProvider provider(boolean enabled, String client, String site, String redirect)
    {
        return new GoogleLoginProvider(new GoogleLoginProperties(enabled, false, client, UUID.randomUUID().toString(),
                redirect, site, null, null, null));
    }

    @Test
    void requiresConfiguredClientAndSameOriginHttpsCallback()
    {
        for (String prefix : List.of("", "/prod-api", "/screen-api"))
        {
            assertTrue(provider(true, CLIENT, SITE + "/", SITE + prefix + PATH).available());
        }
        for (String callback : List.of(SITE + PATH + "?x", SITE + PATH + "#x", SITE + ":8443" + PATH,
                SITE + "/wrong", "https://u@example.org" + PATH, "https://other.org" + PATH))
        {
            assertFalse(provider(true, CLIENT, SITE, callback).available());
        }
        for (String origin : List.of(SITE + "/path", SITE + "?x", SITE + "#x", "http://example.org", "bad"))
        {
            assertFalse(provider(true, CLIENT, origin, origin + PATH).available());
        }
        assertFalse(provider(false, CLIENT, SITE, SITE + PATH).available());
        assertFalse(provider(true, "bad", SITE, SITE + PATH).available());
    }

    @Test
    void encodesAuthorizationParameters()
    {
        var google = provider(true, CLIENT, SITE, SITE + PATH);
        URI url = URI.create(google.authorizationUrl("a+b&c"));
        assertTrue(url.toString().startsWith("https://accounts.google.com/o/oauth2/v2/auth?"));
        var params = List.of(url.getRawQuery().split("&")).stream()
                .map(value -> URLDecoder.decode(value, StandardCharsets.UTF_8)).toList();
        assertEquals(7, params.size());
        assertTrue(params.containsAll(List.of("client_id=" + CLIENT, "redirect_uri=" + SITE + PATH,
                "response_type=code", "scope=openid email profile", "state=a+b&c",
                "access_type=online", "prompt=select_account")));
    }

    @Test
    void exchangesFormCodeAndOnlyAcceptsSafeProfileFields() throws Exception
    {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        String secret = UUID.randomUUID().toString();
        var google = new GoogleLoginProvider(new GoogleLoginProperties(true, true, CLIENT, secret,
                base + PATH, base, base, base + "/authorize", ""));
        var status = new AtomicInteger(200);
        var token = new AtomicReference<>("{\"access_token\":\"fixture\"}");
        String avatar = "https://lh3.googleusercontent.com/a";
        var profile = new AtomicReference<>("{\"sub\":\"sub-1\",\"picture\":\"" + avatar
                + "\",\"name\":\"  A\\n\\u200B" + "😀".repeat(33) + "\"}");
        server.createContext("/token", request -> {
            String body = new String(request.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            var fields = List.of(body.split("&")).stream().map(v -> URLDecoder.decode(v, StandardCharsets.UTF_8)).toList();
            boolean valid = "POST".equals(request.getRequestMethod()) && request.getRequestURI().getQuery() == null
                    && "application/x-www-form-urlencoded".equals(request.getRequestHeaders().getFirst("Content-Type"))
                    && fields.containsAll(List.of("grant_type=authorization_code", "code=a+b&c", "client_id=" + CLIENT,
                            "client_secret=" + secret, "redirect_uri=" + base + PATH));
            reply(request, valid ? status.get() : 400, token.get());
        });
        server.createContext("/userinfo", request -> {
            boolean valid = "GET".equals(request.getRequestMethod())
                    && "Bearer fixture".equals(request.getRequestHeaders().getFirst("Authorization"))
                    && "application/json".equals(request.getRequestHeaders().getFirst("Accept"));
            reply(request, valid ? 200 : 400, profile.get());
        });
        server.start();
        try
        {
            assertTrue(google.available());
            assertTrue(google.authorizationUrl("s").startsWith(base + "/authorize?"));
            assertEquals(new SocialIdentity("google", CLIENT, "sub-1", "A" + "😀".repeat(29), avatar, "2"),
                    google.exchange("a+b&c"));
            profile.set("{\"sub\":\"ok\",\"given_name\":\" Jo \",\"picture\":\"https://evilgoogleusercontent.com/a\"}");
            assertEquals(new SocialIdentity("google", CLIENT, "ok", "Jo", "", "2"), google.exchange("a+b&c"));
            for (String sub : List.of("", "a.b", "x".repeat(192)))
            {
                profile.set("{\"sub\":\"" + sub + "\",\"message\":\"private-body\"}");
                assertFailed(google);
            }
            token.set("{\"message\":\"private-body\"}");
            assertFailed(google);
            token.set("private-body");
            assertFailed(google);
            status.set(503);
            assertFailed(google);
        }
        finally
        {
            server.stop(0);
        }
    }

    @Test
    void usesLocalProxyForBothGoogleCallsOnly() throws Exception
    {
        var proxy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var original = java.net.ProxySelector.getDefault();
        String proxyUrl = "http://127.0.0.1:" + proxy.getAddress().getPort();
        String upstream = "http://oauth.invalid";
        proxy.createContext("/token", request -> reply(request,
                (upstream + "/token").equals(request.getRequestURI().toString()) ? 200 : 400,
                "{\"access_token\":\"fixture\"}"));
        proxy.createContext("/userinfo", request -> reply(request,
                (upstream + "/userinfo").equals(request.getRequestURI().toString()) ? 200 : 400,
                "{\"sub\":\"proxy-user\"}"));
        proxy.start();
        try
        {
            var google = new GoogleLoginProvider(new GoogleLoginProperties(true, true, CLIENT, "fixture",
                    SITE + PATH, SITE, upstream, null, proxyUrl));
            assertEquals(new SocialIdentity("google", CLIENT, "proxy-user", "", "", "2"), google.exchange("code"));
            assertSame(original, java.net.ProxySelector.getDefault());
        }
        finally
        {
            proxy.stop(0);
        }
    }

    @Test
    void rejectsInvalidProxyWithoutExposingInput()
    {
        for (String url : List.of("https://secret:443", "http://secret", "http://secret:65536",
                "http://user:secret@localhost:80", "http://localhost:80/secret", "http://secret:80?key",
                "http://secret:80#fragment", "secret invalid"))
        {
            var failure = assertThrows(IllegalArgumentException.class, () -> new GoogleLoginProvider(
                    new GoogleLoginProperties(true, false, CLIENT, "fixture", SITE + PATH, SITE, null, null, url)));
            assertFalse(failure.getMessage().contains("secret"));
            assertNull(failure.getCause());
        }
    }

    private void assertFailed(GoogleLoginProvider provider)
    {
        var failure = assertThrows(ServiceException.class, () -> provider.exchange("a+b&c"));
        assertEquals("Google 授权暂不可用，请重新发起登录", failure.getMessage());
        assertNull(failure.getCause());
    }

    private void reply(HttpExchange request, int status, String text) throws IOException
    {
        try (request)
        {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            request.sendResponseHeaders(status, bytes.length);
            request.getResponseBody().write(bytes);
        }
    }
}
