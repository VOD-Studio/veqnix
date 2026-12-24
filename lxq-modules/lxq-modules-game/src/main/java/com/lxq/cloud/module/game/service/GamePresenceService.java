package com.lxq.cloud.module.game.service;

import com.lxq.common.redis.service.RedisService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 游戏在线状态服务（断线判胜的权威依据）。
 *
 * <p>game WS 全端断开时在 Redis 记离线时间戳（保留首次断开时间，重连即清除）；
 * "申请判胜"按该时间戳校验对方确实离线超过阈值（默认 120 秒）。
 * 键 TTL 1 天：重启丢失时判胜保守失败（提示离线时长不足），不影响对局继续。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class GamePresenceService
{
    private static final String OFFLINE_KEY_PREFIX = "game:offline:";

    private final RedisService redisService;

    /** 断线判胜阈值（秒），配置 game.disconnect-timeout-seconds */
    @Value("${game.disconnect-timeout-seconds:120}")
    private long disconnectTimeoutSeconds;

    /** 用户任意一端 game WS 连接建立：清除离线时间戳 */
    public void markOnline(Long userId)
    {
        redisService.deleteObject(OFFLINE_KEY_PREFIX + userId);
    }

    /**
     * 用户全部 game WS 断开：记录首次断开时间（已有记录不覆盖——多端先后断开以最早为准）。
     *
     * @return 首次断开的 epoch 毫秒（新记录返回写入值，已存在返回旧值）
     */
    public long markOffline(Long userId)
    {
        String key = OFFLINE_KEY_PREFIX + userId;
        Long existing = redisService.getCacheObject(key);
        long now = System.currentTimeMillis();
        if (existing != null)
        {
            return existing;
        }
        redisService.setCacheObject(key, now, 1L, TimeUnit.DAYS);
        return now;
    }

    /** 离线时长是否已达判胜阈值（无离线记录=在线或记录丢失，一律不满足） */
    public boolean isOfflineBeyondThreshold(Long userId)
    {
        Long since = redisService.getCacheObject(OFFLINE_KEY_PREFIX + userId);
        return since != null
                && System.currentTimeMillis() - since >= disconnectTimeoutSeconds * 1000;
    }

    /** 首次断开时间（epoch 毫秒；无记录返回 null） */
    public Long offlineSince(Long userId)
    {
        return redisService.getCacheObject(OFFLINE_KEY_PREFIX + userId);
    }

    public long thresholdSeconds()
    {
        return disconnectTimeoutSeconds;
    }
}
