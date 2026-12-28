package com.lxq.auth.social;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.system.api.domain.SocialIdentity;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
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
@EnableConfigurationProperties(QqLoginProperties.class)
public class QqLoginProvider implements SocialProvider
{
    private static final String QQ_GRAPH = "https://graph.qq.com";
    private final QqLoginProperties properties;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public QqLoginProvider(QqLoginProperties properties)
    {
        this.properties = properties;
    }

    @Override
    public String id()
    {
        return "qq";
    }

    @Override
    public String displayName()
    {
        return "QQ";
    }

    @Override
    public String clientId()
    {
        return properties.clientId();
    }

    @Override
    public boolean available()
    {
        return properties.enabled() && hasText(properties.clientId()) && properties.clientId().matches("[0-9]{1,64}")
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
        String authorize = demo() && hasText(properties.authorizeUrl())
                ? properties.authorizeUrl() : QQ_GRAPH + "/oauth2.0/authorize";
        String target = url(authorize, Map.of("response_type", "code", "client_id", properties.clientId(),
                "redirect_uri", redirectUri(), "state", state, "scope", "get_user_info"));
        return SocialLoginService.appState(state) ? target + "&display=mobile" : target;
    }

    @Override
    public SocialIdentity exchange(String code)
    {
        String clientId = properties.clientId();
        String base = demo() && hasText(properties.providerBase()) ? properties.providerBase() : QQ_GRAPH;
        JSONObject tokenResponse = get(base + "/oauth2.0/token", Map.of(
                "grant_type", "authorization_code", "client_id", clientId, "client_secret", properties.clientSecret(),
                "code", code, "redirect_uri", redirectUri(), "fmt", "json"));
        String accessToken = tokenResponse.getString("access_token");
        if (!hasText(accessToken))
        {
            throw authorizationFailed();
        }

        SocialIdentity identity = verifiedIdentity(base, id(), clientId, accessToken);
        return profile(base, clientId, accessToken, identity);
    }

    String unionScope(String provider)
    {
        return available() ? properties.unionScope(provider) : null;
    }

    SocialIdentity androidIdentity(String accessToken)
    {
        if (accessToken == null || !accessToken.matches("[A-Za-z0-9._~-]{16,512}")) throw authorizationFailed();
        String clientId = properties.androidClientId();
        SocialIdentity identity = verifiedIdentity(QQ_GRAPH, QqAndroidProvider.ID, clientId, accessToken);
        try
        {
            return profile(QQ_GRAPH, clientId, accessToken, identity);
        }
        catch (ServiceException ex)
        {
            // 拉取 QQ 资料失败时不阻断手机 QQ 登录，由门户兜底默认昵称头像。
            return identity;
        }
    }

    private SocialIdentity verifiedIdentity(String base, String provider, String clientId, String accessToken)
    {
        String scope = unionScope(provider);
        String endpoint = base + "/oauth2.0/me";
        var basic = Map.of("access_token", accessToken, "fmt", "json");
        JSONObject subject = get(endpoint, scope == null ? basic :
                Map.of("access_token", accessToken, "fmt", "json", "unionid", "1"));
        boolean denied = scope != null && "100048".equals(subject.getString("error"));
        if (denied) subject = get(endpoint, basic);
        String openId = subject.getString("openid");
        if (!"0".equals(subject.getString("error", "0")) || !clientId.equals(subject.getString("client_id"))
                || openId == null || !openId.matches("[a-zA-Z0-9_-]{1,191}"))
        {
            throw authorizationFailed();
        }

        String unionId = !denied && subject.get("unionid") instanceof String value
                && value.matches("[a-zA-Z0-9_-]{36,191}") ? value : null;
        var union = scope == null ? null : new SocialIdentity.QqUnion(scope, unionId);
        return new SocialIdentity(provider, clientId, openId, "", "", "2", union);
    }

    private SocialIdentity profile(String base, String clientId, String accessToken, SocialIdentity identity)
    {
        String openId = identity.subject();
        JSONObject profile = get(base + "/user/get_user_info", Map.of(
                "access_token", accessToken, "oauth_consumer_key", clientId, "openid", openId));
        if (!"0".equals(profile.getString("ret")))
        {
            throw authorizationFailed();
        }
        String avatar = "";
        for (String field : new String[] {"figureurl_qq_2", "figureurl_qq_1", "figureurl_2", "figureurl_1", "figureurl"})
        {
            avatar = avatarUrl(profile.getString(field));
            if (!avatar.isEmpty())
            {
                break;
            }
        }
        // QQ 在性别缺失时会把 gender 默认成“男”，gender_type 则返回默认值 2。
        String sex = switch (profile.getString("gender", "").toLowerCase(Locale.ROOT))
        {
            case "女", "female" -> "1";
            case "男", "male" -> "2".equals(profile.getString("gender_type", "2")) ? "2" : "0";
            default -> "2";
        };
        String nickname = profile.getString("nickname", "").replaceAll("[\\p{Cc}\\p{Cf}]", "").strip();
        int nameLength = Math.min(30, nickname.codePointCount(0, nickname.length()));
        return new SocialIdentity(identity.provider(), clientId, openId,
                nickname.substring(0, nickname.offsetByCodePoints(0, nameLength)), avatar, sex, identity.qqUnion());
    }

    private boolean validSite()
    {
        try
        {
            URI redirect = URI.create(properties.redirectUri());
            URI portal = URI.create(properties.portalOrigin());
            return webUrl(redirect) && webUrl(portal)
                    && (redirect.getPath().endsWith("/auth/social/qq/callback")
                        || "/prod-api/auth/qq/callback".equals(redirect.getRawPath()))
                    && redirect.getRawQuery() == null && portal.getRawQuery() == null
                    && (portal.getPath().isEmpty() || "/".equals(portal.getPath()))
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
                && ("https".equals(uri.getScheme()) || (demo() && "http".equals(uri.getScheme())));
    }

    private String avatarUrl(String value)
    {
        if (value == null || value.length() > 254)
        {
            return "";
        }
        try
        {
            URI uri = URI.create(value);
            String host = uri.getHost();
            if (host == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null)
            {
                return "";
            }
            if (demo() && uri.resolve("/").toString().equals(portalOrigin() + "/")
                    && uri.getPath().startsWith("/qq-demo/"))
            {
                return value;
            }
            host = host.toLowerCase(Locale.ROOT);
            if (uri.getPort() == -1 && (host.equals("qlogo.cn") || host.endsWith(".qlogo.cn")
                    || host.equals("qpic.cn") || host.endsWith(".qpic.cn")))
            {
                if ("https".equals(uri.getScheme()))
                {
                    return value;
                }
                if ("http".equals(uri.getScheme()))
                {
                    return "https" + value.substring(4);
                }
            }
        }
        catch (IllegalArgumentException ex)
        {
            // 授权资料缺少可用头像时由门户显示默认头像。
        }
        return "";
    }

    JSONObject get(String endpoint, Map<String, String> parameters)
    {
        try
        {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url(endpoint, parameters)))
                    .timeout(Duration.ofSeconds(7)).header("Accept", "application/json").GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 200)
            {
                String body = response.body().strip();
                if (body.startsWith("callback(") && body.endsWith(";"))
                {
                    body = body.substring(0, body.length() - 1).stripTrailing();
                }
                if (body.startsWith("callback(") && body.endsWith(")"))
                {
                    body = body.substring(9, body.length() - 1).strip();
                }
                JSONObject parsed = JSON.parseObject(body);
                if (parsed != null)
                {
                    return parsed;
                }
            }
        }
        catch (InterruptedException ex)
        {
            Thread.currentThread().interrupt();
        }
        catch (IOException | RuntimeException ex)
        {
            // 上游异常可能含带令牌的网址，勿透传异常正文。
        }
        throw authorizationFailed();
    }

    private static String url(String endpoint, Map<String, String> parameters)
    {
        return endpoint + "?" + parameters.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    private static boolean hasText(String value)
    {
        return value != null && !value.isBlank();
    }

    private static ServiceException authorizationFailed()
    {
        return new ServiceException("QQ 授权暂不可用，请重新发起登录");
    }
}
