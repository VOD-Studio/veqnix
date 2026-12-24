package com.lxq.cloud.module.im.service;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 用户在线状态服务。
 *
 * <p>一个用户的多个 WebSocket 连接存入同一个 Redis Set，短 TTL 用于在服务异常退出时
 * 自动清理状态。该实现只使用 Redis 3.2 已支持的命令。</p>
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImOnlineService
{
    private static final Logger log = LoggerFactory.getLogger(ImOnlineService.class);

    private static final String ONLINE_KEY_PREFIX = "im:online:";

    private static final Duration ONLINE_TTL = Duration.ofSeconds(90);

    private final StringRedisTemplate redisTemplate;

    /**
     * @return 连接前是否为全局离线状态
     */
    public boolean connect(Long userId, String sessionId)
    {
        String key = key(userId);
        boolean firstConnection = !Boolean.TRUE.equals(redisTemplate.hasKey(key));
        redisTemplate.opsForSet().add(key, sessionId);
        redisTemplate.expire(key, ONLINE_TTL);
        return firstConnection;
    }

    public void heartbeat(Long userId, String sessionId)
    {
        connect(userId, sessionId);
    }

    /**
     * @return 断开后是否已没有任何在线连接
     */
    public boolean disconnect(Long userId, String sessionId)
    {
        String key = key(userId);
        try
        {
            redisTemplate.opsForSet().remove(key, sessionId);
            Long size = redisTemplate.opsForSet().size(key);
            if (size == null || size == 0)
            {
                redisTemplate.delete(key);
                return true;
            }
            else
            {
                redisTemplate.expire(key, ONLINE_TTL);
                return false;
            }
        }
        catch (RuntimeException exception)
        {
            log.warn("清理用户在线状态失败，userId={}", userId);
            return false;
        }
    }

    public boolean isOnline(Long userId)
    {
        return userId != null && Boolean.TRUE.equals(redisTemplate.hasKey(key(userId)));
    }

    /** 对已知用户批量查状态，保留每个用户的 EXISTS 结果。 */
    public Set<Long> onlineUserIds(Collection<Long> userIds)
    {
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty())
        {
            return Set.of();
        }
        RedisSerializer<String> serializer = redisTemplate.getStringSerializer();
        List<Object> results = redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            for (Long userId : ids)
            {
                connection.keyCommands().exists(serializer.serialize(key(userId)));
            }
            return null;
        });
        Set<Long> online = new HashSet<>();
        for (int i = 0; i < ids.size(); i++)
        {
            if (Boolean.TRUE.equals(results.get(i)))
            {
                online.add(ids.get(i));
            }
        }
        return online;
    }

    /** 游标获取全局在线用户，供用户目录跨页在线优先排序。 */
    public Set<Long> onlineUserIds()
    {
        Set<Long> userIds = new HashSet<>();
        ScanOptions options = ScanOptions.scanOptions().match(ONLINE_KEY_PREFIX + "*").count(256).build();
        try (Cursor<String> keys = redisTemplate.scan(options))
        {
            keys.forEachRemaining(key -> {
                try
                {
                    userIds.add(Long.parseLong(key.substring(ONLINE_KEY_PREFIX.length())));
                }
                catch (NumberFormatException ignored)
                {
                    // 非数字后缀的键不属于在线状态。
                }
            });
        }
        return userIds;
    }

    private String key(Long userId)
    {
        return ONLINE_KEY_PREFIX + userId;
    }
}
