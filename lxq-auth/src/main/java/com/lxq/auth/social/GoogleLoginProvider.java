package com.lxq.auth.social;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.system.api.domain.SocialIdentity;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Component
@EnableConfigurationProperties(GoogleLoginProperties.class)
public class GoogleLoginProvider implements SocialProvider
{
    private final GoogleLoginProperties properties;
    private final HttpClient http;

    public GoogleLoginProvider(GoogleLoginProperties properties)
    {
        this.properties = properties;
        var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5));
        if (hasText(properties.proxyUrl()))
        {
            builder.proxy(googleProxy(properties.proxyUrl()));
        }
        this.http = builder.build();
    }

    private static ProxySelector googleProxy(String value)
    {
        try
        {
            URI uri = URI.create(value.strip());
            if ("http".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getPort() > 0 && uri.getPort() <= 65535 && uri.getRawUserInfo() == null
                    && uri.getRawQuery() == null && uri.getRawFragment() == null
                    && (uri.getRawPath().isEmpty() || "/".equals(uri.getRawPath())))
            {
                return ProxySelector.of(InetSocketAddress.createUnresolved(uri.getHost(), uri.getPort()));
            }
        }
        catch (IllegalArgumentException ignored)
        {
            // 不将可能包含凭据的原始地址写入启动日志。
        }
        throw new IllegalArgumentException("social.google.proxy-url 必须是 http://主机:端口");
    }

    @Override
    public String id()
    {
        return "google";
    }

    @Override
    public String displayName()
    {
        return "Google";
    }

    @Override
    public String clientId()
    {
        return properties.clientId();
    }

    @Override
    public boolean available()
    {
        return properties.enabled() && clientId() != null
                && clientId().matches("[A-Za-z0-9._-]{10,128}\\.apps\\.googleusercontent\\.com")
                && hasText(properties.clientSecret()) && validSite();
    }

    @Override
    public boolean demo()
    {
        return properties.demo();
    }

    @Override
    public String redirectUri()
    {
        return properties.redirectUri();
    }

    @Override
    public String portalOrigin()
    {
        return URI.create(properties.portalOrigin()).resolve("/").toString().replaceFirst("/$", "");
    }

    @Override
    public String authorizationUrl(String state)
    {
        String url = demo() && hasText(properties.authorizeUrl())
                ? properties.authorizeUrl() : "https://accounts.google.com/o/oauth2/v2/auth";
        return url + "?" + form(Map.of("response_type", "code", "client_id", clientId(), "redirect_uri", redirectUri(),
                "scope", "openid email profile", "state", state, "access_type", "online", "prompt", "select_account"));
    }

    @Override
    public SocialIdentity exchange(String code)
    {
        try
        {
            boolean local = demo() && hasText(properties.providerBase());
            String tokenUrl = local ? properties.providerBase() + "/token" : "https://oauth2.googleapis.com/token";
            String profileUrl = local ? properties.providerBase() + "/userinfo" : "https://openidconnect.googleapis.com/v1/userinfo";
            String body = form(Map.of("grant_type", "authorization_code", "code", code, "client_id", clientId(),
                    "client_secret", properties.clientSecret(), "redirect_uri", redirectUri()));
            JSONObject token = send(HttpRequest.newBuilder(URI.create(tokenUrl))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body)));
            if (!(token.get("access_token") instanceof String accessToken) || accessToken.isBlank())
            {
                throw authorizationFailed();
            }
            JSONObject profile = send(HttpRequest.newBuilder(URI.create(profileUrl))
                    .header("Authorization", "Bearer " + accessToken).GET());
            if (!(profile.get("sub") instanceof String subject) || !subject.matches("[A-Za-z0-9_-]{1,191}"))
            {
                throw authorizationFailed();
            }
            String name = cleanName(profile.getString("name"));
            if (name.isEmpty())
            {
                name = cleanName(profile.getString("given_name"));
            }
            int length = Math.min(30, name.codePointCount(0, name.length()));
            return new SocialIdentity(id(), clientId(), subject, name.substring(0, name.offsetByCodePoints(0, length)),
                    avatarUrl(profile.getString("picture")), "2");
        }
        catch (InterruptedException ex)
        {
            Thread.currentThread().interrupt();
        }
        catch (IOException | RuntimeException ex)
        {
            // 上游响应及请求异常可能包含令牌，统一转换为不含原文的业务异常。
        }
        throw authorizationFailed();
    }

    private JSONObject send(HttpRequest.Builder builder) throws IOException, InterruptedException
    {
        HttpRequest request = builder.timeout(Duration.ofSeconds(7)).header("Accept", "application/json").build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200)
        {
            throw authorizationFailed();
        }
        return JSON.parseObject(response.body());
    }

    private boolean validSite()
    {
        try
        {
            URI redirect = URI.create(redirectUri());
            URI portal = URI.create(properties.portalOrigin());
            return webUrl(redirect) && webUrl(portal)
                    && redirect.getRawPath().endsWith("/auth/social/google/callback")
                    && redirect.getRawQuery() == null && portal.getRawQuery() == null
                    && (portal.getRawPath().isEmpty() || "/".equals(portal.getRawPath()))
                    && redirect.resolve("/").equals(portal.resolve("/"));
        }
        catch (IllegalArgumentException | NullPointerException ex)
        {
            return false;
        }
    }

    private boolean webUrl(URI uri)
    {
        return uri.getHost() != null && uri.getRawUserInfo() == null && uri.getRawFragment() == null
                && uri.getPort() != 0 && uri.getPort() <= 65535
                && ("https".equals(uri.getScheme()) || (demo() && "http".equals(uri.getScheme())));
    }

    private String avatarUrl(String value)
    {
        if (hasText(value) && value.length() <= 255)
        {
            try
            {
                URI uri = URI.create(value);
                if (webUrl(uri))
                {
                    String host = uri.getHost().toLowerCase(Locale.ROOT);
                    if (host.equals("googleusercontent.com") || host.endsWith(".googleusercontent.com"))
                    {
                        return value;
                    }
                }
            }
            catch (IllegalArgumentException ex)
            {
                // 无效头像使用平台默认值。
            }
        }
        return "";
    }

    private static String cleanName(String value)
    {
        return value == null ? "" : value.replaceAll("[\\p{Cc}\\p{Cf}]", "").strip();
    }

    private static String form(Map<String, String> values)
    {
        return values.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    private static boolean hasText(String value)
    {
        return value != null && !value.isBlank();
    }

    private static ServiceException authorizationFailed()
    {
        return new ServiceException("Google 授权暂不可用，请重新发起登录");
    }
}
