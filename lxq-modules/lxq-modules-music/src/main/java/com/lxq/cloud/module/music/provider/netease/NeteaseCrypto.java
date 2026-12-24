package com.lxq.cloud.module.music.provider.netease;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

/**
 * 网易云 weapi / eapi 请求加密（纯 JDK 实现）。
 *
 * <p>常量来自网易云网页端/客户端公开 JS，是协议参数而非本项目密钥：weapi 靠 RSA 保护每次随机的
 * secretKey，eapi 用固定 key + MD5 摘要做完整性校验。算法与 kite（Go）一致，eapi 有 golden vector 单测守护。</p>
 *
 * @author lxq
 */
public final class NeteaseCrypto
{
    private static final String WEAPI_NONCE = "0CoJUm6Qyw8W8jud";

    private static final byte[] WEAPI_IV = "0102030405060708".getBytes(StandardCharsets.US_ASCII);

    private static final BigInteger RSA_EXPONENT = new BigInteger("010001", 16);

    private static final BigInteger RSA_MODULUS = new BigInteger(
            "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7",
            16);

    private static final byte[] EAPI_KEY = "e82ckenh8dichen8".getBytes(StandardCharsets.US_ASCII);

    private static final String SECRET_CHARSET = "abcdefghijklmnopqrstuvwxyz0123456789";

    private static final SecureRandom RANDOM = new SecureRandom();

    private NeteaseCrypto()
    {
    }

    /** weapi 加密结果：params（base64）+ encSecKey（256 位十六进制） */
    public record WeApi(String params, String encSecKey)
    {
    }

    public static WeApi weapi(String json)
    {
        return weapi(json, randomSecretKey());
    }

    /** 指定 secretKey 时输出确定（单测用） */
    static WeApi weapi(String json, String secretKey)
    {
        String first = aesCbcBase64(json, WEAPI_NONCE.getBytes(StandardCharsets.US_ASCII));
        String second = aesCbcBase64(first, secretKey.getBytes(StandardCharsets.US_ASCII));
        return new WeApi(second, rsaNoPadding(new StringBuilder(secretKey).reverse().toString()));
    }

    /**
     * eapi 加密：wire path（/eapi/...）的摘要路径为 /api/...；
     * 明文 = path-36cd479b6b5-json-36cd479b6b5-md5("nobody"+path+"use"+json+"md5forencrypt")，AES-ECB 后大写十六进制。
     */
    public static String eapi(String wirePath, String json)
    {
        String digestPath = wirePath.replaceFirst("eapi", "api");
        String digest = md5Hex("nobody" + digestPath + "use" + json + "md5forencrypt");
        String plain = digestPath + "-36cd479b6b5-" + json + "-36cd479b6b5-" + digest;
        try
        {
            Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(EAPI_KEY, "AES"));
            return HexFormat.of().formatHex(cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8))).toUpperCase(Locale.ROOT);
        }
        catch (GeneralSecurityException e)
        {
            throw new IllegalStateException("eapi 加密失败", e);
        }
    }

    private static String aesCbcBase64(String text, byte[] key)
    {
        try
        {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(WEAPI_IV));
            return Base64.getEncoder().encodeToString(cipher.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        }
        catch (GeneralSecurityException e)
        {
            throw new IllegalStateException("weapi 加密失败", e);
        }
    }

    /** 网易云的 RSA 是教科书式模幂（无填充）：反转后的 key 按 ASCII 转大整数 */
    private static String rsaNoPadding(String reversedKey)
    {
        BigInteger plain = new BigInteger(1, reversedKey.getBytes(StandardCharsets.US_ASCII));
        String hex = plain.modPow(RSA_EXPONENT, RSA_MODULUS).toString(16);
        return "0".repeat(Math.max(0, 256 - hex.length())) + hex;
    }

    private static String randomSecretKey()
    {
        StringBuilder sb = new StringBuilder(16);
        for (int i = 0; i < 16; i++)
        {
            sb.append(SECRET_CHARSET.charAt(RANDOM.nextInt(SECRET_CHARSET.length())));
        }
        return sb.toString();
    }

    static String md5Hex(String text)
    {
        try
        {
            return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8)));
        }
        catch (GeneralSecurityException e)
        {
            throw new IllegalStateException("MD5 不可用", e);
        }
    }
}
