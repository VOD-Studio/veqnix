package com.lxq.cloud.module.music.service;

import com.lxq.cloud.module.music.config.MusicProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.function.Function;

/**
 * 播放链接签名：stream 端点在匿名白名单里（{@code <audio>} 不带鉴权头），身份由签名承载。
 *
 * <p>签名覆盖 songId、签发对象 userId（0=匿名）与过期时间，不覆盖 quality（只能向下选音质，上限由服务端封顶）。
 * 不出现在本服务响应里的歌曲换不到签名，匿名访客因此只能播站点歌单内的歌。</p>
 *
 * @author lxq
 */
@Component
public class MusicStreamSigner
{
    private static final Logger log = LoggerFactory.getLogger(MusicStreamSigner.class);

    private static final String STREAM_PATH = "/api/music/stream/";
    private static final Base64.Encoder SIGNATURE_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final SecretKeySpec key;

    private final long ttlSeconds;

    private final long userTtlSeconds;

    @Autowired
    public MusicStreamSigner(MusicProperties properties)
    {
        this(properties.getStream().getSigningKey(), properties.getStream().getTtlHours(),
                properties.getStream().getUserTtlMinutes());
    }

    MusicStreamSigner(String signingKey, int ttlHours)
    {
        this(signingKey, ttlHours, 60);
    }

    MusicStreamSigner(String signingKey, int ttlHours, int userTtlMinutes)
    {
        if (signingKey == null || signingKey.strip().length() < 16)
        {
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            this.key = new SecretKeySpec(random, "HmacSHA256");
            log.warn("[Music] 未配置 music.stream.signing-key（或不足 16 字符），本次启动使用随机密钥：重启后已签发的播放链接全部失效");
        }
        else
        {
            this.key = new SecretKeySpec(signingKey.strip().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        }
        this.ttlSeconds = Math.max(1, ttlHours) * 3600L;
        this.userTtlSeconds = Math.max(5, userTtlMinutes) * 60L;
    }

    /**
     * 相对路径 /api/music/stream/{songId}?u=&exp=&sig=。
     * 登录用户的链接携带其平台权益，有效期短（默认 60 分钟），退出登录后很快作废；匿名链接 6 小时。
     */
    public String streamPath(String songId, long userId)
    {
        return streamPathSigner(userId).apply(songId);
    }

    /** 同一响应中的歌曲顺序签发，复用初始化过的 Mac 和到期时间。 */
    Function<String, String> streamPathSigner(long userId)
    {
        long exp = System.currentTimeMillis() / 1000 + (userId > 0 ? userTtlSeconds : ttlSeconds);
        Mac mac = newMac();
        String query = "?u=" + userId + "&exp=" + exp + "&sig=";
        return songId -> STREAM_PATH + songId + query + sign(songId, userId, exp, mac);
    }

    public boolean verify(String songId, long userId, long exp, String sig)
    {
        if (sig == null || exp < System.currentTimeMillis() / 1000)
        {
            return false;
        }
        byte[] expected = sign(songId, userId, exp).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, sig.getBytes(StandardCharsets.US_ASCII));
    }

    public boolean expired(long exp)
    {
        return exp < System.currentTimeMillis() / 1000;
    }

    String sign(String songId, long userId, long exp)
    {
        return sign(songId, userId, exp, newMac());
    }

    private static String sign(String songId, long userId, long exp, Mac mac)
    {
        byte[] digest = mac.doFinal((songId + ":" + userId + ":" + exp).getBytes(StandardCharsets.UTF_8));
        return SIGNATURE_ENCODER.encodeToString(digest);
    }

    private Mac newMac()
    {
        try
        {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac;
        }
        catch (GeneralSecurityException e)
        {
            throw new IllegalStateException("HmacSHA256 不可用", e);
        }
    }
}
