package com.lxq.cloud.module.music.provider.netease;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.music.provider.MusicProviderException;
import com.lxq.cloud.module.music.provider.MusicProviderException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 网易云 HTTP 传输层：weapi / eapi 加密 POST 与明文 GET，统一请求头、Set-Cookie 提取、错误归类、
 * 指数退避重试与熔断（连续 5 次上游故障熔断 30 秒）。
 *
 * <p>Cookie 只在本类与调用方之间以字符串流转，任何日志不打印 cookie 与加密参数。</p>
 *
 * @author lxq
 */
public class NeteaseHttpClient
{
    private static final Logger log = LoggerFactory.getLogger(NeteaseHttpClient.class);

    static final String BASE_URL = "https://music.163.com";

    /** 桌面客户端 UA（大部分接口） */
    static final String DESKTOP_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) NeteaseMusicDesktop/2.3.17.1034";

    /** 移动端 UA：网易云按 UA 分配 CDN 节点，取播放直链必须用它（桌面 UA 拿到的节点回源鉴权 403） */
    static final String MOBILE_UA = "NeteaseMusic/9.0.60 (iPhone; iOS 17.0; zh_CN)";

    private static final int MAX_RETRIES = 2;

    private static final long RETRY_BASE_MS = 200;

    private static final int BREAKER_THRESHOLD = 5;

    private static final long BREAKER_OPEN_MS = 30_000;

    private final HttpClient http;

    private final ObjectMapper objectMapper;

    private final Duration timeout;

    private final String baseUrl;

    private final AtomicInteger consecutiveFailures = new AtomicInteger();

    private final AtomicLong openUntil = new AtomicLong();

    /** 响应：业务 JSON + 上游下发的 Set-Cookie（"k=v; k=v"，无则空串） */
    public record Response(JsonNode body, String setCookie)
    {
    }

    public NeteaseHttpClient(ObjectMapper objectMapper, int timeoutSeconds, String proxy)
    {
        this(objectMapper, timeoutSeconds, proxy, BASE_URL);
    }

    NeteaseHttpClient(ObjectMapper objectMapper, int timeoutSeconds, String proxy, String baseUrl)
    {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER);
        if (proxy != null && !proxy.isBlank())
        {
            URI uri = URI.create(proxy.strip());
            builder.proxy(ProxySelector.of(new InetSocketAddress(uri.getHost(), uri.getPort())));
        }
        this.http = builder.build();
        this.objectMapper = objectMapper;
        this.timeout = Duration.ofSeconds(Math.max(3, timeoutSeconds));
        this.baseUrl = baseUrl;
    }

    /** 熔断中返回 true（后台状态卡片显示"降级"） */
    public boolean circuitOpen()
    {
        return System.currentTimeMillis() < openUntil.get();
    }

    public Response weapi(String path, Map<String, Object> params, String cookie)
    {
        return execute(() -> {
            Map<String, Object> body = new LinkedHashMap<>(params);
            String csrf = cookieValue(cookie, "__csrf");
            if (csrf != null)
            {
                body.put("csrf_token", csrf);
            }
            NeteaseCrypto.WeApi enc = NeteaseCrypto.weapi(toJson(body));
            return post(path, form(Map.of("params", enc.params(), "encSecKey", enc.encSecKey())), cookie, DESKTOP_UA);
        }, path);
    }

    public Response eapi(String path, Map<String, Object> params, String cookie, boolean mobileUa)
    {
        return execute(() -> post(path, form(Map.of("params", NeteaseCrypto.eapi(path, toJson(params)))), cookie,
                mobileUa ? MOBILE_UA : DESKTOP_UA), path);
    }

    /** 明文 GET（网易云对匿名 weapi 有限制，搜索/热搜/联想走 /api/... 明文接口） */
    public Response get(String path, Map<String, Object> params, String cookie)
    {
        return execute(() -> {
            String query = form(params);
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path + (query.isEmpty() ? "" : "?" + query)))
                    .GET();
            return send(builder, cookie, DESKTOP_UA);
        }, path);
    }

    // ============ 管线：熔断 → 重试 { 发送 → 错误归类 } ============

    private interface Call
    {
        Response run() throws IOException, InterruptedException;
    }

    private Response execute(Call call, String path)
    {
        if (circuitOpen())
        {
            throw new MusicProviderException(Reason.UPSTREAM, "网易云熔断中");
        }
        MusicProviderException last = null;
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++)
        {
            try
            {
                Response response = call.run();
                consecutiveFailures.set(0);
                return response;
            }
            catch (MusicProviderException e)
            {
                last = e;
            }
            catch (IOException e)
            {
                last = new MusicProviderException(Reason.UPSTREAM, "网易云不可达：" + e.getClass().getSimpleName(), e);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                throw new MusicProviderException(Reason.UPSTREAM, "请求被中断");
            }
            if (!last.isRetryable() || last.is(Reason.RATE_LIMITED))
            {
                // 业务错误（未登录/不存在）说明上游是通的，不计入熔断。
                // 限流也不在本请求内重试：200/400ms 的退避远短于上游限流窗口，立刻重打只会延长被限时间
                consecutiveFailures.set(0);
                throw last;
            }
            if (attempt < MAX_RETRIES)
            {
                sleep(RETRY_BASE_MS << attempt);
            }
        }
        if (consecutiveFailures.incrementAndGet() >= BREAKER_THRESHOLD)
        {
            openUntil.set(System.currentTimeMillis() + BREAKER_OPEN_MS);
            consecutiveFailures.set(0);
            log.warn("[Music] 网易云连续失败，熔断 {} 秒（最后一次 {} {}）", BREAKER_OPEN_MS / 1000, path, last.getMessage());
        }
        throw last;
    }

    private Response post(String path, String form, String cookie, String ua) throws IOException, InterruptedException
    {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form));
        return send(builder, cookie, ua);
    }

    private Response send(HttpRequest.Builder builder, String cookie, String ua) throws IOException, InterruptedException
    {
        builder.timeout(timeout)
                .header("Referer", BASE_URL)
                .header("User-Agent", ua)
                .header("Cookie", withRememberMe(cookie));
        HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        int status = response.statusCode();
        if (status == 401)
        {
            throw new MusicProviderException(Reason.UNAUTHORIZED, "HTTP 401");
        }
        if (status == 301 || status == 302)
        {
            // HTTP 重定向不是可靠的登录失效信号（接口迁移/风控跳转也会 302）：按 UNAUTHORIZED 处理会把正常账号
            // 落库标记失效。登录失效以响应体业务码 301 与资料接口 account.id 为准（withBinding 的会话预检会兜住）
            throw new MusicProviderException(Reason.INVALID_RESPONSE, "HTTP " + status + " 重定向");
        }
        if (status == 460)
        {
            throw new MusicProviderException(Reason.RATE_LIMITED, "HTTP 460");
        }
        if (status != 200)
        {
            throw new MusicProviderException(Reason.UPSTREAM, "HTTP " + status);
        }
        JsonNode body = parse(response.body());
        checkBusinessCode(body);
        return new Response(body, extractSetCookie(response.headers().allValues("set-cookie")));
    }

    private JsonNode parse(String text)
    {
        if (text == null || text.isBlank())
        {
            // 网易云判定"可疑请求"时会回 200 空 body
            throw new MusicProviderException(Reason.INVALID_RESPONSE, "网易云返回空响应");
        }
        try
        {
            return objectMapper.readTree(text);
        }
        catch (JsonProcessingException e)
        {
            throw new MusicProviderException(Reason.INVALID_RESPONSE, "网易云响应不是 JSON");
        }
    }

    /** 业务码归类（与 kite 的 mapBodyCode 一致）；800~803 为扫码状态码，交给调用方解析 */
    static void checkBusinessCode(JsonNode body)
    {
        if (!body.has("code"))
        {
            return;
        }
        int code = body.path("code").asInt(200);
        String message = body.path("message").asText(body.path("msg").asText(""));
        switch (code)
        {
            case 200, 800, 801, 802, 803 ->
            {
            }
            case 301, -462 -> throw new MusicProviderException(Reason.UNAUTHORIZED, "code=" + code);
            case 404, 512 -> throw new MusicProviderException(Reason.NOT_FOUND, "code=" + code);
            case 460, 461, 466, -300 -> throw new MusicProviderException(Reason.RATE_LIMITED, "code=" + code);
            case 501, 502, 503, 506, 509, -200 -> throw new MusicProviderException(Reason.UPSTREAM, "code=" + code);
            default ->
            {
                if (code < 0 || code >= 500)
                {
                    throw new MusicProviderException(Reason.UPSTREAM, "code=" + code + " " + message);
                }
            }
        }
    }

    // ============ cookie 工具 ============

    /** __remember_me=true 是网易云判断"非恶意请求"的标志 cookie，缺失时部分接口回空 body */
    static String withRememberMe(String cookie)
    {
        if (cookie == null || cookie.isBlank())
        {
            return "__remember_me=true";
        }
        return cookie.contains("__remember_me") ? cookie : cookie + "; __remember_me=true";
    }

    /** 多个 Set-Cookie 头合并为 "k=v; k=v"（同名后者覆盖） */
    static String extractSetCookie(List<String> headers)
    {
        Map<String, String> merged = new LinkedHashMap<>();
        for (String header : headers)
        {
            String pair = header.split(";", 2)[0].strip();
            int eq = pair.indexOf('=');
            if (eq > 0)
            {
                merged.put(pair.substring(0, eq).strip(), pair.substring(eq + 1));
            }
        }
        StringJoiner joiner = new StringJoiner("; ");
        merged.forEach((k, v) -> joiner.add(k + "=" + v));
        return joiner.toString();
    }

    /** 把上游新下发的项合并进已有 cookie：同名替换并保留位置，新项追加（续期只下发变化项） */
    public static String mergeCookies(String base, String update)
    {
        if (update == null || update.isBlank())
        {
            return base == null ? "" : base;
        }
        Map<String, String> merged = parseCookies(base);
        merged.putAll(parseCookies(update));
        StringJoiner joiner = new StringJoiner("; ");
        merged.forEach((k, v) -> joiner.add(k + "=" + v));
        return joiner.toString();
    }

    static String cookieValue(String cookie, String name)
    {
        String value = parseCookies(cookie).get(name);
        return value == null || value.isEmpty() ? null : value;
    }

    private static Map<String, String> parseCookies(String cookie)
    {
        Map<String, String> map = new LinkedHashMap<>();
        if (cookie == null)
        {
            return map;
        }
        for (String part : cookie.split(";"))
        {
            String item = part.strip();
            int eq = item.indexOf('=');
            if (eq > 0)
            {
                map.put(item.substring(0, eq).strip(), item.substring(eq + 1));
            }
        }
        return map;
    }

    private String toJson(Map<String, Object> params)
    {
        try
        {
            return objectMapper.writeValueAsString(params);
        }
        catch (JsonProcessingException e)
        {
            throw new IllegalStateException("序列化请求参数失败", e);
        }
    }

    private static String form(Map<String, ?> params)
    {
        StringJoiner joiner = new StringJoiner("&");
        params.forEach((k, v) -> {
            if (v != null)
            {
                joiner.add(URLEncoder.encode(k, StandardCharsets.UTF_8) + "=" + URLEncoder.encode(String.valueOf(v), StandardCharsets.UTF_8));
            }
        });
        return joiner.toString();
    }

    private static void sleep(long ms)
    {
        try
        {
            Thread.sleep(ms);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }
}
