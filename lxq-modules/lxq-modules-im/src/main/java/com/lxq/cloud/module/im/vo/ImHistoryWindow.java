package com.lxq.cloud.module.im.vo;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.lxq.common.core.exception.ServiceException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/** 按本站消息 ID 双向读取。仅查询可见记录，多取一行判断边界，不执行 COUNT 或深 OFFSET。 */
public record ImHistoryWindow<T>(List<T> records, boolean hasMore, boolean hasNewer)
{
    public static <E, V> ImHistoryWindow<V> read(String cursor, Long anchor, int requested,
            Supplier<QueryWrapper<E>> visible, Function<QueryWrapper<E>, List<E>> fetch,
            Function<List<E>, List<V>> convert)
    {
        int size = Math.max(1, Math.min(requested, 100));
        boolean latest = "latest".equals(cursor);
        boolean around = "around".equals(cursor);
        boolean after = "after".equals(cursor);
        if (!latest && ((anchor == null || anchor <= 0) || (!around && !after && !"before".equals(cursor))))
        {
            throw new ServiceException("无效的消息位置");
        }
        List<E> rows = new ArrayList<>();
        boolean hasMore = false;
        boolean hasNewer = false;
        if (!after)
        {
            QueryWrapper<E> older = visible.get();
            if (around) older.le("id", anchor);
            else if (!latest) older.lt("id", anchor);
            rows.addAll(fetch.apply(older.orderByDesc("id").last("LIMIT " + (size + 1))));
            hasMore = rows.size() > size;
            if (hasMore) rows.remove(size);
            Collections.reverse(rows);
        }
        if (after || around)
        {
            List<E> newer = fetch.apply(visible.get().gt("id", anchor).orderByAsc("id").last("LIMIT " + (size + 1)));
            hasNewer = newer.size() > size;
            rows.addAll(newer.subList(0, Math.min(size, newer.size())));
        }
        return new ImHistoryWindow<>(convert.apply(rows), hasMore, hasNewer);
    }
}
