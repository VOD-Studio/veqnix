package com.lxq.cloud.module.music.service;

import com.lxq.cloud.module.music.config.MusicProperties;
import com.lxq.cloud.module.music.provider.MusicCredential;
import com.lxq.cloud.module.music.provider.MusicId;
import com.lxq.cloud.module.music.provider.MusicProvider;
import com.lxq.cloud.module.music.provider.MusicProviderException;
import com.lxq.cloud.module.music.provider.MusicProviderException.Reason;
import com.lxq.cloud.module.music.provider.MusicProviderRegistry;
import com.lxq.cloud.module.music.provider.MusicQuality;
import com.lxq.cloud.module.music.provider.ProviderModels.Profile;
import com.lxq.cloud.module.music.provider.ProviderModels.SongUrl;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/**
 * 签名播放：校验签名 → 以签发对象（uid）当前的平台凭据取上游直链 → 302。
 *
 * <p>直链几十分钟过期，绝不落库，只按「平台 + 凭据指纹 + 歌曲 + 音质」短缓存 10 分钟；凭据变化（换绑/续期/失效）后
 * 指纹随之变化，不会复用旧账号的权益结果。指纹是凭据 SHA-256 前 8 字节，缓存键里不出现明文。</p>
 *
 * @author lxq
 */
@Service
public class MusicStreamService
{
    private static final Logger log = LoggerFactory.getLogger(MusicStreamService.class);

    private static final String URL_CACHE = "music:url:";

    private final MusicStreamSigner signer;

    private final MusicAccountService accountService;

    private final MusicProviderRegistry registry;

    private final RedisService redisService;

    private final MusicProperties properties;

    public MusicStreamService(MusicStreamSigner signer, MusicAccountService accountService, MusicProviderRegistry registry,
            RedisService redisService, MusicProperties properties)
    {
        this.signer = signer;
        this.accountService = accountService;
        this.registry = registry;
        this.redisService = redisService;
        this.properties = properties;
    }

    /** 结果：url 非空即 302；否则按 reason 返回错误（与 kite-player 协议的 reason 命名一致） */
    public record StreamResult(String url, boolean trial, long trialStartMs, long trialEndMs, int status,
            String reason, String message)
    {
        static StreamResult error(int status, String reason, String message)
        {
            return new StreamResult(null, false, 0, 0, status, reason, message);
        }
    }

    public StreamResult resolve(String songId, long uid, long exp, String sig, String quality)
    {
        MusicId id;
        try
        {
            id = MusicId.parse(songId);
        }
        catch (ServiceException e)
        {
            return StreamResult.error(400, "INVALID_ID", "歌曲 ID 不合法");
        }
        if (signer.expired(exp))
        {
            return StreamResult.error(403, "LINK_EXPIRED", "播放链接已过期，请重新获取");
        }
        if (!signer.verify(songId, uid, exp, sig))
        {
            return StreamResult.error(403, "LINK_INVALID", "播放链接无效");
        }
        if (!registry.isEnabled(id.provider()))
        {
            return StreamResult.error(404, "UNPLAYABLE", "该音乐平台未开启");
        }
        MusicProvider provider = registry.of(id);
        MusicAccountService.Binding binding = uid > 0 ? accountService.binding(uid, provider.code())
                : MusicAccountService.Binding.ANONYMOUS;
        return resolvePlayback(provider, id.rawId(), quality, binding, null, false);
    }

    /** 在签发前检查同一账号和音质的实际播放结果，预热签名播放接口使用的缓存。 */
    StreamResult checkPlayback(MusicProvider provider, String rawId, String quality,
            MusicAccountService.Binding binding, String access)
    {
        return resolvePlayback(provider, rawId, quality, binding, access, true);
    }

    private StreamResult resolvePlayback(MusicProvider provider, String rawId, String quality,
            MusicAccountService.Binding binding, String access, boolean verifyAccountOnDenial)
    {
        String cap = MusicQuality.normalize(properties.getQuality());
        String level = quality == null || quality.isBlank() ? cap : MusicQuality.cap(MusicQuality.normalize(quality), cap);
        if (binding.expired())
        {
            return playAfterExpiry(provider, rawId, level, access);
        }
        try
        {
            StreamResult result = fetchWithQualityFallback(provider, rawId, level, binding.credential(), verifyAccountOnDenial);
            if (verifyAccountOnDenial && !binding.anonymous() && (result.url() == null || result.trial())
                    && MusicId.NETEASE.equals(provider.code()))
            {
                // 网易云的单曲接口有时对过期登录也只返回试听或空直链，需要单独判断会话。
                Profile profile = provider.profile(binding.credential());
                String boundId = binding.account().getProviderUserId();
                if (profile == null || (boundId != null && !boundId.equals(profile.userId())))
                {
                    throw new MusicProviderException(Reason.UNAUTHORIZED, "绑定网易云登录态与当前账号不一致");
                }
            }
            return result.url() != null ? result : explainDenial(result.reason(), provider.displayName(), binding.anonymous(), access);
        }
        catch (MusicProviderException e)
        {
            if (e.is(Reason.UNAUTHORIZED))
            {
                if (binding.anonymous())
                {
                    return StreamResult.error(403, "ACCOUNT_REQUIRED", "请绑定" + provider.displayName() + "账号后播放这首歌");
                }
                accountService.markExpired(binding.account());
                return playAfterExpiry(provider, rawId, level, access);
            }
            return failure(e);
        }
    }

    /** 会话失效以后公开完整曲目仍可播放。需要授权的曲目明确提示换绑。 */
    private StreamResult playAfterExpiry(MusicProvider provider, String rawId, String level, String access)
    {
        if (!"vip".equals(access) && !"paid".equals(access))
        {
            try
            {
                StreamResult publicTrack = fetchWithQualityFallback(provider, rawId, level, MusicCredential.ANONYMOUS, false);
                if (publicTrack.url() != null && !publicTrack.trial()) return publicTrack;
            }
            catch (MusicProviderException e)
            {
                return failure(e);
            }
        }
        return expiredAccount(provider);
    }

    private StreamResult fetchWithQualityFallback(MusicProvider provider, String rawId, String level, MusicCredential credential,
            boolean recheckTrial)
    {
        StreamResult result = fetch(provider, rawId, level, credential, recheckTrial);
        boolean canTryStandard = result.trial() || "UNAVAILABLE".equals(result.reason())
                || (!credential.anonymous() && "VIP_REQUIRED".equals(result.reason()));
        if ("standard".equals(level) || !canTryStandard)
        {
            return result;
        }
        StreamResult standard;
        try
        {
            standard = fetch(provider, rawId, "standard", credential, recheckTrial);
        }
        catch (MusicProviderException e)
        {
            if (result.url() != null && !e.is(Reason.UNAUTHORIZED)) return result;
            throw e;
        }
        if (standard.url() != null && (result.url() == null || !standard.trial()))
        {
            cache(cacheKey(provider, rawId, level, credential), standard);
            return standard;
        }
        return "UNAVAILABLE".equals(result.reason()) ? standard : result;
    }

    private StreamResult fetch(MusicProvider provider, String rawId, String level, MusicCredential credential, boolean recheckTrial)
    {
        String key = cacheKey(provider, rawId, level, credential);
        String cached = redisService.getCacheObject(key);
        if (cached != null)
        {
            StreamResult hit = decode(cached);
            // 已登录用户可能刚开通权益，点击播放时确认之前只有试听的曲目是否已经解锁。
            if (!recheckTrial || !hit.trial()) return hit;
        }
        SongUrl url = provider.songUrl(rawId, level, credential);
        if (url.url() == null || url.url().isEmpty())
        {
            return StreamResult.error(404, url.denial() == null ? "UNAVAILABLE" : url.denial().name(), "当前没有可播放音源");
        }
        StreamResult result = new StreamResult(url.url(), url.trial(), url.trialStartMs(), url.trialEndMs(), 302, null, null);
        cache(key, result);
        return result;
    }

    private void cache(String key, StreamResult result)
    {
        redisService.setCacheObject(key, encode(result), 600L, TimeUnit.SECONDS);
    }

    private static String cacheKey(MusicProvider provider, String rawId, String level, MusicCredential credential)
    {
        return URL_CACHE + provider.code() + ":" + fingerprint(credential) + ":" + rawId + ":" + level;
    }

    static StreamResult expiredAccount(MusicProvider provider)
    {
        return StreamResult.error(403, "ACCOUNT_EXPIRED", provider.displayName() + "绑定账号登录已失效，请重新扫码绑定");
    }

    private static StreamResult explainDenial(String reason, String platform, boolean anonymous, String access)
    {
        if ("UNAVAILABLE".equals(reason))
        {
            if ("vip".equals(access)) reason = "VIP_REQUIRED";
            if ("paid".equals(access)) reason = "PURCHASE_REQUIRED";
        }
        return switch (reason)
        {
            case "VIP_REQUIRED" -> anonymous
                    ? StreamResult.error(403, "ACCOUNT_REQUIRED", "这是" + platform + "VIP 歌曲，请绑定有该曲播放权益的账号")
                    : StreamResult.error(403, reason, "这是" + platform + "VIP 歌曲，当前绑定账号未获得该曲播放权限");
            case "PURCHASE_REQUIRED" -> anonymous
                    ? StreamResult.error(403, "ACCOUNT_REQUIRED", "这首歌需要购买，请绑定已购买的" + platform + "账号")
                    : StreamResult.error(403, reason, "这首歌需要单独购买，请用当前绑定账号在" + platform + "确认购买状态");
            case "COPYRIGHT_RESTRICTED" -> StreamResult.error(403, reason, platform + "提示这首歌受版权限制，无法播放");
            case "REGION_RESTRICTED" -> StreamResult.error(403, reason, platform + "提示这首歌在当前地区无法播放");
            default -> StreamResult.error(404, "UNAVAILABLE", platform + "暂未提供可播放音源，请在原平台查看曲目状态");
        };
    }

    private StreamResult failure(MusicProviderException e)
    {
        if (e.is(Reason.NOT_FOUND))
        {
            return StreamResult.error(404, "UNAVAILABLE", "音乐平台未找到这首歌的可播放音源");
        }
        if (e.is(Reason.RATE_LIMITED))
        {
            return StreamResult.error(429, "RATE_LIMITED", e.userMessage());
        }
        log.warn("[Music] 取播放链接失败 reason={} {}", e.getReason(), e.getMessage());
        return StreamResult.error(502, "UPSTREAM_ERROR", e.userMessage());
    }

    static String fingerprint(MusicCredential credential)
    {
        if (credential.anonymous())
        {
            return "anon";
        }
        try
        {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(credential.value().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException(e);
        }
    }

    private static String encode(StreamResult result)
    {
        return (result.trial() ? "1" : "0") + "|" + result.trialStartMs() + "|" + result.trialEndMs() + "|" + result.url();
    }

    private static StreamResult decode(String value)
    {
        String[] parts = value.split("\\|", 4);
        return new StreamResult(parts[3], "1".equals(parts[0]), Long.parseLong(parts[1]), Long.parseLong(parts[2]),
                302, null, null);
    }
}
