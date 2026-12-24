package com.lxq.common.redis.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import com.alibaba.fastjson2.JSONException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.BoundSetOperations;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.stereotype.Component;

/**
 * spring redis 工具类
 *
 * @author lxq
 **/
@SuppressWarnings(value = { "unchecked", "rawtypes" })
@Component
public class RedisService
{
    private static final int KEY_BATCH_SIZE = 128;
    private static final StringRedisSerializer SCRIPT_ARGUMENTS = new StringRedisSerializer();

    @Autowired
    public RedisTemplate redisTemplate;

    /**
     * 取值并删除的原子脚本：语义等价 GETDEL，但兼容 Redis < 6.2（GETDEL 是 6.2 新命令，
     * 本机环境实测不支持，直接调用报 "ERR unknown command 'GETDEL'" 导致注册/改密 500）
     */
    private static final DefaultRedisScript<String> GET_AND_DELETE_SCRIPT = new DefaultRedisScript<>(
            "local v = redis.call('GET', KEYS[1]); if v then redis.call('DEL', KEYS[1]) end; return v",
            String.class);

    private static final DefaultRedisScript<Long> INCREMENT_WITH_EXPIRY = new DefaultRedisScript<>(
            "local n = redis.call('INCR', KEYS[1]); redis.call('PEXPIRE', KEYS[1], ARGV[1]); return n", Long.class);

    /**
     * 缓存基本的对象，Integer、String、实体类等
     *
     * @param key 缓存的键值
     * @param value 缓存的值
     */
    public <T> void setCacheObject(final String key, final T value)
    {
        redisTemplate.opsForValue().set(key, value);
    }

    /**
     * 缓存基本的对象，Integer、String、实体类等
     *
     * @param key 缓存的键值
     * @param value 缓存的值
     * @param timeout 时间
     * @param timeUnit 时间颗粒度
     */
    public <T> void setCacheObject(final String key, final T value, final Long timeout, final TimeUnit timeUnit)
    {
        redisTemplate.opsForValue().set(key, value, timeout, timeUnit);
    }

    /** 原子更新仍存在的缓存及其有效期。 */
    public <T> boolean setCacheObjectIfPresent(String key, T value, long timeout, TimeUnit timeUnit)
    {
        return Boolean.TRUE.equals(redisTemplate.opsForValue().setIfPresent(key, value, timeout, timeUnit));
    }

    /**
     * 设置有效时间
     *
     * @param key Redis键
     * @param timeout 超时时间
     * @return true=设置成功；false=设置失败
     */
    public boolean expire(final String key, final long timeout)
    {
        return expire(key, timeout, TimeUnit.SECONDS);
    }

    /**
     * 设置有效时间
     *
     * @param key Redis键
     * @param timeout 超时时间
     * @param unit 时间单位
     * @return true=设置成功；false=设置失败
     */
    public boolean expire(final String key, final long timeout, final TimeUnit unit)
    {
        return redisTemplate.expire(key, timeout, unit);
    }

    /**
     * 获取有效时间
     *
     * @param key Redis键
     * @return 有效时间
     */
    public long getExpire(final String key)
    {
        return redisTemplate.getExpire(key);
    }

    /**
     * 判断 key是否存在
     *
     * @param key 键
     * @return true 存在 false不存在
     */
    public Boolean hasKey(String key)
    {
        return redisTemplate.hasKey(key);
    }

    /**
     * 获得缓存的基本对象。
     *
     * @param key 缓存键值
     * @return 缓存键值对应的数据
     */
    public <T> T getCacheObject(final String key)
    {
        ValueOperations<String, T> operation = redisTemplate.opsForValue();
        return operation.get(key);
    }

    /** 分批读取值，跳过已过期、类型不符或内容损坏的记录。 */
    public <T> void forEachCacheObject(Collection<String> keys, Class<T> type, BiConsumer<String, T> consumer)
    {
        ValueOperations<String, Object> values = redisTemplate.opsForValue();
        Iterator<String> iterator = keys.iterator();
        while (iterator.hasNext())
        {
            List<String> batch = nextKeyBatch(iterator);
            List<Object> records;
            try
            {
                records = values.multiGet(batch);
            }
            catch (SerializationException | JSONException e)
            {
                // 一个损坏的会话不能影响同批的其他会话，例如密码重置时的下线操作。
                for (String key : batch)
                {
                    Object record;
                    try
                    {
                        record = values.get(key);
                    }
                    catch (SerializationException | JSONException badRecord)
                    {
                        continue;
                    }
                    if (type.isInstance(record))
                    {
                        consumer.accept(key, type.cast(record));
                    }
                }
                continue;
            }
            if (records != null)
            {
                for (int i = 0; i < records.size(); i++)
                {
                    Object record = records.get(i);
                    if (type.isInstance(record))
                    {
                        consumer.accept(batch.get(i), type.cast(record));
                    }
                }
            }
        }
    }

    /**
     * 原子读取并删除单次令牌，适合验证码、一次性确认令牌等场景。
     */
    public <T> T getAndDeleteCacheObject(final String key)
    {
        // 不用 opsForValue().getAndDelete()：其依赖 Redis 6.2+ 的 GETDEL 命令，低版本直接报错
        return (T) redisTemplate.execute(GET_AND_DELETE_SCRIPT, Collections.singletonList(key));
    }

    /**
     * 原子自增计数并（重新）设置过期时间，返回自增后的值。适合失败次数、频率限制等计数器：
     * 先 get 再 set 的写法在并发下会互相覆盖（一批并行请求都读到同一个旧值），计数永远涨不上去。
     * 计数以纯数字存储，getCacheObject 读回为 Integer/Long。
     */
    public long increment(final String key, final long timeout, final TimeUnit unit)
    {
        // Lua 的 PEXPIRE 参数需要十进制文本，FastJSON 的类型标记会为 Long 数字加后缀。
        Long value = (Long) redisTemplate.execute(INCREMENT_WITH_EXPIRY, SCRIPT_ARGUMENTS,
                redisTemplate.getValueSerializer(), List.of(key), Long.toString(unit.toMillis(timeout)));
        return value == null ? 0L : value;
    }

    /**
     * 删除单个对象
     *
     * @param key
     */
    public boolean deleteObject(final String key)
    {
        return redisTemplate.delete(key);
    }

    /**
     * 删除集合对象
     *
     * @param collection 多个对象
     * @return
     */
    public boolean deleteObject(final Collection collection)
    {
        return redisTemplate.delete(collection) > 0;
    }

    /**
     * 缓存List数据
     *
     * @param key 缓存的键值
     * @param dataList 待缓存的List数据
     * @return 缓存的对象
     */
    public <T> long setCacheList(final String key, final List<T> dataList)
    {
        Long count = redisTemplate.opsForList().rightPushAll(key, dataList);
        return count == null ? 0 : count;
    }

    /**
     * 获得缓存的list对象
     *
     * @param key 缓存的键值
     * @return 缓存键值对应的数据
     */
    public <T> List<T> getCacheList(final String key)
    {
        return redisTemplate.opsForList().range(key, 0, -1);
    }

    /**
     * 缓存Set
     *
     * @param key 缓存键值
     * @param dataSet 缓存的数据
     * @return 缓存数据的对象
     */
    public <T> BoundSetOperations<String, T> setCacheSet(final String key, final Set<T> dataSet)
    {
        BoundSetOperations<String, T> setOperation = redisTemplate.boundSetOps(key);
        Iterator<T> it = dataSet.iterator();
        while (it.hasNext())
        {
            setOperation.add(it.next());
        }
        return setOperation;
    }

    /**
     * 获得缓存的set
     *
     * @param key
     * @return
     */
    public <T> Set<T> getCacheSet(final String key)
    {
        return redisTemplate.opsForSet().members(key);
    }

    /**
     * 缓存Map
     *
     * @param key
     * @param dataMap
     */
    public <T> void setCacheMap(final String key, final Map<String, T> dataMap)
    {
        if (dataMap != null) {
            redisTemplate.opsForHash().putAll(key, dataMap);
        }
    }

    /**
     * 获得缓存的Map
     *
     * @param key
     * @return
     */
    public <T> Map<String, T> getCacheMap(final String key)
    {
        return redisTemplate.opsForHash().entries(key);
    }

    /**
     * 往Hash中存入数据
     *
     * @param key Redis键
     * @param hKey Hash键
     * @param value 值
     */
    public <T> void setCacheMapValue(final String key, final String hKey, final T value)
    {
        redisTemplate.opsForHash().put(key, hKey, value);
    }

    /**
     * 获取Hash中的数据
     *
     * @param key Redis键
     * @param hKey Hash键
     * @return Hash中的对象
     */
    public <T> T getCacheMapValue(final String key, final String hKey)
    {
        HashOperations<String, String, T> opsForHash = redisTemplate.opsForHash();
        return opsForHash.get(key, hKey);
    }

    /**
     * 获取多个Hash中的数据
     *
     * @param key Redis键
     * @param hKeys Hash键集合
     * @return Hash对象集合
     */
    public <T> List<T> getMultiCacheMapValue(final String key, final Collection<Object> hKeys)
    {
        return redisTemplate.opsForHash().multiGet(key, hKeys);
    }

    /**
     * 删除Hash中的某条数据
     *
     * @param key Redis键
     * @param hKey Hash键
     * @return 是否成功
     */
    public boolean deleteCacheMapValue(final String key, final String hKey)
    {
        return redisTemplate.opsForHash().delete(key, hKey) > 0;
    }

    /** 分批扫描匹配的键。SCAN 可能返回重复键，因此在返回前去重。 */
    public Collection<String> keys(final String pattern)
    {
        Set<String> keys = new LinkedHashSet<>();
        try (Cursor<String> cursor = scanKeys(pattern))
        {
            cursor.forEachRemaining(keys::add);
        }
        return keys;
    }

    /** 渐进扫描并异步释放匹配的值，清理大缓存时减少 Redis 主线程的阻塞。 */
    public void deleteMatchingKeys(String pattern)
    {
        try (Cursor<String> cursor = scanKeys(pattern))
        {
            while (cursor.hasNext())
            {
                redisTemplate.unlink(nextKeyBatch(cursor));
            }
        }
    }

    private Cursor<String> scanKeys(String pattern)
    {
        return redisTemplate.scan(ScanOptions.scanOptions().match(pattern).count(KEY_BATCH_SIZE).build());
    }

    private static List<String> nextKeyBatch(Iterator<String> keys)
    {
        List<String> batch = new ArrayList<>(KEY_BATCH_SIZE);
        while (keys.hasNext() && batch.size() < KEY_BATCH_SIZE)
        {
            batch.add(keys.next());
        }
        return batch;
    }
}
