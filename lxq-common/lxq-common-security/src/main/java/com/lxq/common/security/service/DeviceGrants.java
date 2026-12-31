package com.lxq.common.security.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/** 设备密钥从不出现在 JSON、URL 或登录用户对象中。每个会话独立命名，迟到的响应不能覆盖新账号。 */
@Component
public class DeviceGrants
{
    public static final Duration LIFETIME = Duration.ofDays(180);
    public static final long ACCESS_MINUTES = 720;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String COOKIE = "__Host-lxq-device-";
    private final StringRedisTemplate redis;

    // 单次轮换，短暂保留上一枚摘要以容忍回包丢失。旧密钥重试不能延长自身的宽限期。
    private static final DefaultRedisScript<Long> ROTATE = new DefaultRedisScript<>("""
            local current = redis.call('get',KEYS[1])
            if not current then return 0 end
            if current == ARGV[1] then
              redis.call('setex',KEYS[2],120,current)
            elseif redis.call('get',KEYS[2]) ~= ARGV[1] then
              return 0
            end
            redis.call('setex',KEYS[1],ARGV[3],ARGV[2])
            return 1
            """, Long.class);

    public DeviceGrants(StringRedisTemplate redis)
    {
        this.redis = redis;
    }

    static boolean requested(HttpServletRequest request)
    {
        return request != null && "v1".equals(request.getHeader("X-LXQ-Device-Session"));
    }

    void issue(String id, HttpServletResponse response)
    {
        String secret = randomSecret();
        redis.opsForValue().set(key(id), digest(secret), LIFETIME);
        cookie(response, id, secret);
    }

    public boolean rotate(HttpServletRequest request, HttpServletResponse response, String id)
    {
        if (!requested(request) || id == null || !id.matches("[a-f0-9-]{36}") || request.getCookies() == null)
        {
            return false;
        }
        for (Cookie cookie : request.getCookies())
        {
            if (!cookie.getName().equals(COOKIE + id)) continue;
            String next = randomSecret();
            Long ok = redis.execute(ROTATE, List.of(key(id), key(id) + ":previous"),
                    digest(cookie.getValue()), digest(next), Long.toString(LIFETIME.toSeconds()));
            if (!Long.valueOf(1).equals(ok)) return false;
            cookie(response, id, next);
            return true;
        }
        return false;
    }

    public void forget(String id, HttpServletResponse response)
    {
        redis.delete(List.of(key(id), key(id) + ":previous"));
        cookie(response, id, "");
    }

    private static String key(String id)
    {
        return "device:grant:{" + id + "}";
    }

    private static String randomSecret()
    {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static String digest(String value)
    {
        try
        {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        }
        catch (NoSuchAlgorithmException impossible)
        {
            throw new IllegalStateException(impossible);
        }
    }

    private static void cookie(HttpServletResponse response, String id, String secret)
    {
        response.setHeader("Cache-Control", "no-store");
        response.addHeader("Set-Cookie", ResponseCookie.from(COOKIE + id, secret)
                .secure(true).httpOnly(true).sameSite("Strict").path("/")
                .maxAge(secret.isEmpty() ? Duration.ZERO : LIFETIME).build().toString());
    }
}
