package com.lxq.cloud.module.im.realtime;

import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** 每个登录会话最多一个挂起请求。事件只通知重新鉴权拉取，不载入消息内容。 */
@Component
public class ImUnreadSignals
{
    private final Map<Long, Map<String, Runnable>> waiting = new ConcurrentHashMap<>();

    public Runnable subscribe(Long userId, String session, Runnable wake)
    {
        Runnable[] replaced = new Runnable[1];
        waiting.compute(userId, (id, current) -> {
            Map<String, Runnable> entries = current == null ? new HashMap<>() : current;
            replaced[0] = entries.put(session, wake);
            return entries;
        });
        if (replaced[0] != null) replaced[0].run();
        return () -> waiting.computeIfPresent(userId, (id, entries) -> {
            entries.remove(session, wake);
            return entries.isEmpty() ? null : entries;
        });
    }

    public void changed(Long userId)
    {
        if (userId == null) return;
        Map<String, Runnable> entries = waiting.remove(userId);
        if (entries != null) entries.values().forEach(Runnable::run);
    }
}
