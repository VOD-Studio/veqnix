package com.lxq.common.redis.service;

import com.alibaba.fastjson2.JSONException;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class RedisServiceBatchTest
{
    private final RedisService redis = new RedisService();
    private final RedisTemplate<String, Object> template = mock(RedisTemplate.class);
    private final ValueOperations<String, Object> values = mock(ValueOperations.class);

    RedisServiceBatchTest()
    {
        redis.redisTemplate = template;
        when(template.opsForValue()).thenReturn(values);
    }

    @Test
    void clearUnlinksInBoundedBatchesAndClosesCursor()
    {
        List<String> keys = IntStream.range(0, 300).mapToObj(i -> "key:" + i).toList();
        Iterator<String> iterator = keys.iterator();
        Cursor<String> cursor = mock(Cursor.class);
        when(template.scan(any(ScanOptions.class))).thenReturn(cursor);
        when(cursor.hasNext()).thenAnswer(invocation -> iterator.hasNext());
        when(cursor.next()).thenAnswer(invocation -> iterator.next());

        redis.deleteMatchingKeys("key:*");

        verify(template).unlink(keys.subList(0, 128));
        verify(template).unlink(keys.subList(128, 256));
        verify(template).unlink(keys.subList(256, 300));
        verify(cursor).close();
        verify(template, never()).keys(any());
    }

    @Test
    void readsValuesInBatchesWithoutLosingKeysForMissingOrWrongTypeValues()
    {
        List<String> keys = IntStream.range(0, 300).mapToObj(i -> "key:" + i).toList();
        when(values.multiGet(anyList())).thenAnswer(invocation -> {
            List<String> batch = invocation.getArgument(0);
            return batch.stream().map(key -> switch (key)
            {
                case "key:25" -> null;
                case "key:130" -> 130;
                default -> key;
            }).toList();
        });
        Map<String, String> records = new LinkedHashMap<>();

        redis.forEachCacheObject(keys, String.class, records::put);

        assertEquals(298, records.size());
        assertEquals("key:131", records.get("key:131"));
        verify(values, times(3)).multiGet(anyList());
        verify(values, never()).get(any());
    }

    @Test
    void oneCorruptRecordDoesNotSkipTheRestOfTheBatch()
    {
        List<String> keys = List.of("bad", "good");
        when(values.multiGet(keys)).thenThrow(new JSONException("invalid JSON"));
        when(values.get("bad")).thenThrow(new JSONException("invalid JSON"));
        when(values.get("good")).thenReturn("value");
        Map<String, String> records = new LinkedHashMap<>();

        redis.forEachCacheObject(keys, String.class, records::put);

        assertEquals(Map.of("good", "value"), records);
    }

    @Test
    void incrementPassesAnUnquotedDecimalTtlToRedis()
    {
        redis.increment("limiter", 1, TimeUnit.MINUTES);

        verify(template).execute(any(RedisScript.class), any(StringRedisSerializer.class), isNull(),
                eq(List.of("limiter")), eq("60000"));
    }
}
