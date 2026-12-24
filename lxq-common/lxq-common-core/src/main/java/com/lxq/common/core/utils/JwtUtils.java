package com.lxq.common.core.utils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Map;

import javax.crypto.SecretKey;

import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.constant.TokenConstants;
import com.lxq.common.core.text.Convert;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.security.Keys;

/**
 * Jwt工具类
 *
 * <p>签名密钥优先从环境变量 {@code JWT_SECRET} 或 Spring 配置 {@code security.jwt.secret} 注入；
 * 经过 SHA-512 派生为 64 字节 HS512 密钥。未配置时生成当前进程内随机密钥（便于本地开发与单测，
 * 生产环境务必显式配置固定强随机密钥，否则重启后现有登录态会失效）。
 *
 * @author lxq
 */
public class JwtUtils
{
    private static volatile SecretKey signingKey = initDefaultKey();
    private static volatile JwtParser signedTokenParser = buildParser(signingKey);

    private static SecretKey initDefaultKey()
    {
        String envSecret = System.getenv(TokenConstants.SECRET_ENV_KEY);
        if (envSecret == null || envSecret.isBlank())
        {
            envSecret = System.getProperty("security.jwt.secret");
        }
        if (envSecret != null && !envSecret.isBlank())
        {
            return deriveKey(envSecret.trim());
        }
        byte[] randomBytes = new byte[64];
        new SecureRandom().nextBytes(randomBytes);
        return Keys.hmacShaKeyFor(randomBytes);
    }

    /** 由 Spring 启动配置注入外部 JWT 签名密钥（非空时覆盖默认密钥）。 */
    public static synchronized void configureSecret(String rawSecret)
    {
        if (rawSecret == null || rawSecret.isBlank())
        {
            return;
        }
        SecretKey key = deriveKey(rawSecret.trim());
        signingKey = key;
        signedTokenParser = buildParser(key);
    }

    private static SecretKey deriveKey(String rawSecret)
    {
        try
        {
            MessageDigest digest = MessageDigest.getInstance("SHA-512");
            byte[] keyBytes = digest.digest(rawSecret.getBytes(StandardCharsets.UTF_8));
            return Keys.hmacShaKeyFor(keyBytes);
        }
        catch (Exception e)
        {
            throw new IllegalStateException("JWT 签名密钥初始化失败", e);
        }
    }

    private static JwtParser buildParser(SecretKey key)
    {
        return Jwts.parser().verifyWith(key).build();
    }

    /**
     * 从数据声明生成令牌
     *
     * @param claims 数据声明
     * @return 令牌
     */
    public static String createToken(Map<String, Object> claims)
    {
        return Jwts.builder().claims(claims).signWith(signingKey, Jwts.SIG.HS512).compact();
    }

    /**
     * 从令牌中获取数据声明
     *
     * @param token 令牌
     * @return 数据声明；解析失败（过期/伪造/格式错误）返回 null
     */
    public static Claims parseToken(String token)
    {
        try
        {
            return signedTokenParser.parseSignedClaims(token).getPayload();
        }
        catch (JwtException | IllegalArgumentException e)
        {
            return null;
        }
    }

    /**
     * 根据令牌获取用户标识
     *
     * @param token 令牌
     * @return 用户ID
     */
    public static String getUserKey(String token)
    {
        Claims claims = parseToken(token);
        return claims == null ? "" : getValue(claims, SecurityConstants.USER_KEY);
    }

    /**
     * 根据令牌获取用户标识
     *
     * @param claims 身份信息
     * @return 用户ID
     */
    public static String getUserKey(Claims claims)
    {
        return getValue(claims, SecurityConstants.USER_KEY);
    }

    /**
     * 根据令牌获取用户ID
     *
     * @param token 令牌
     * @return 用户ID
     */
    public static String getUserId(String token)
    {
        Claims claims = parseToken(token);
        return claims == null ? "" : getValue(claims, SecurityConstants.DETAILS_USER_ID);
    }

    /**
     * 根据身份信息获取用户ID
     *
     * @param claims 身份信息
     * @return 用户ID
     */
    public static String getUserId(Claims claims)
    {
        return getValue(claims, SecurityConstants.DETAILS_USER_ID);
    }

    /**
     * 根据令牌获取用户名
     *
     * @param token 令牌
     * @return 用户名
     */
    public static String getUserName(String token)
    {
        Claims claims = parseToken(token);
        return claims == null ? "" : getValue(claims, SecurityConstants.DETAILS_USERNAME);
    }

    /**
     * 根据身份信息获取用户名
     *
     * @param claims 身份信息
     * @return 用户名
     */
    public static String getUserName(Claims claims)
    {
        return getValue(claims, SecurityConstants.DETAILS_USERNAME);
    }

    /**
     * 根据身份信息获取键值
     *
     * @param claims 身份信息
     * @param key 键
     * @return 值
     */
    public static String getValue(Claims claims, String key)
    {
        return Convert.toStr(claims.get(key), "");
    }
}
