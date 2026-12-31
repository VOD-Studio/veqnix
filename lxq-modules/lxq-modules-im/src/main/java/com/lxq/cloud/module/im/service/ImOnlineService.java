package com.lxq.cloud.module.im.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 用户在线状态服务。
 *
 * <p>连接和前台状态分别按连接 ID 到期。Lua 原子更新多端聚合值，仅在状态变化时推送。</p>
 */
@Service
@RequiredArgsConstructor
public class ImOnlineService
{
    private static final String ONLINE_KEY_PREFIX = "im:connections:";
    private final StringRedisTemplate redisTemplate;

    public enum Change { NONE, OFFLINE, AWAY, ONLINE }

    // score 为到期毫秒。连续后台心跳只延长连接寿命，不能重置 60 秒宽限期。
    private static final DefaultRedisScript<Long> UPDATE = new DefaultRedisScript<>("""
            local now = tonumber(ARGV[1])
            local id = ARGV[2]
            local mode = ARGV[3]
            local alive, front, state = KEYS[1], KEYS[2], KEYS[3]
            local previous = tonumber(redis.call('get',state)) or 1
            redis.call('zremrangebyscore',alive,'-inf',now)
            if mode == 'disconnect' then
              redis.call('zrem',alive,id)
              redis.call('zrem',front,id)
            elseif mode ~= 'check' then
              local expiry = now + 90000
              if mode == 'background' then
                if redis.call('zscore',alive,id) then
                  expiry = math.min(tonumber(redis.call('zscore',front,id)) or 0, now + 60000)
                else
                  expiry = now + 60000
                end
              end
              redis.call('zadd',alive,now+90000,id)
              redis.call('zadd',front,expiry,id)
            end
            redis.call('zremrangebyscore',front,'-inf',now)
            local next = 1
            if redis.call('zcard',alive) > 0 then
              next = redis.call('zcard',front) > 0 and 3 or 2
              redis.call('pexpire',alive,90000)
              redis.call('pexpire',front,90000)
              redis.call('setex',state,150,next)
            else
              redis.call('del',alive,front,state)
            end
            if previous == next then return 0 end
            return next
            """, Long.class);

    public Change heartbeat(Long userId, String sessionId, boolean foreground)
    {
        return update(userId, sessionId, foreground ? "foreground" : "background");
    }

    public Change check(Long userId)
    {
        return update(userId, "", "check");
    }

    public Change disconnect(Long userId, String sessionId)
    {
        return update(userId, sessionId, "disconnect");
    }

    private Change update(Long userId, String id, String mode)
    {
        String key = key(userId);
        Long result = redisTemplate.execute(UPDATE, List.of(key, key + ":front", key + ":state"),
                Long.toString(System.currentTimeMillis()), id, mode);
        return Change.values()[Objects.requireNonNull(result).intValue()];
    }

    public boolean isOnline(Long userId)
    {
        return userId != null && onlineUserIds(List.of(userId)).contains(userId);
    }

    public Set<Long> onlineUserIds(Collection<Long> userIds)
    {
        return active(userIds, ":front");
    }

    public Set<Long> awayUserIds(Collection<Long> userIds, Set<Long> online)
    {
        return active(userIds.stream().filter(id -> !online.contains(id)).toList(), "");
    }

    private Set<Long> active(Collection<Long> userIds, String suffix)
    {
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Set.of();
        long now = System.currentTimeMillis();
        RedisSerializer<String> serializer = redisTemplate.getStringSerializer();
        List<Object> results = redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            for (Long userId : ids)
            {
                connection.zSetCommands().zCount(serializer.serialize(key(userId) + suffix),
                        now + 1, Double.POSITIVE_INFINITY);
            }
            return null;
        });
        Set<Long> online = new HashSet<>();
        for (int i = 0; i < ids.size(); i++)
        {
            if (results.get(i) instanceof Number count && count.longValue() > 0) online.add(ids.get(i));
        }
        return online;
    }

    /** 游标获取全局在线用户，供用户目录跨页在线优先排序。 */
    public Set<Long> onlineUserIds()
    {
        Set<Long> userIds = new HashSet<>();
        ScanOptions options = ScanOptions.scanOptions().match(ONLINE_KEY_PREFIX + "*:front").count(256).build();
        try (Cursor<String> keys = redisTemplate.scan(options))
        {
            keys.forEachRemaining(key -> {
                try
                {
                    userIds.add(Long.parseLong(key.substring(ONLINE_KEY_PREFIX.length(), key.length() - ":front".length())));
                }
                catch (NumberFormatException ignored)
                {
                    // 非数字后缀的键不属于在线状态。
                }
            });
        }
        return onlineUserIds(userIds);
    }

    private String key(Long userId)
    {
        return ONLINE_KEY_PREFIX + userId;
    }
}
