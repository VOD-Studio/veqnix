package com.lxq.cloud.module.game.websocket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.common.security.auth.LoginSessionsRevoked;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 游戏 WebSocket 多连接注册表（与 im 的 ImSessionRegistry 同构：多端在线、入站活跃打点、
 * 空闲清扫判死、synchronized 串行写、写失败立即关连接走标准清理）。
 *
 * <p>单实例直推（不经 Redis Pub/Sub）：monomer 单进程部署，房间双方都在本实例；
 * 若未来多实例化，需照 im 的 ImRealtimePublisher 模式引入频道广播。
 *
 * @author lxq
 */
@Component
@RequiredArgsConstructor
public class GameSessionRegistry
{
    private static final Logger log = LoggerFactory.getLogger(GameSessionRegistry.class);

    private final ObjectMapper objectMapper;

    private final Map<Long, Map<String, WebSocketSession>> userSessions = new ConcurrentHashMap<>();

    /** 会话最近入站活跃时间（sessionId → epoch ms） */
    private final Map<String, Long> lastActiveBySession = new ConcurrentHashMap<>();

    /** 观战订阅：roomId → 订阅会话 ID 集合（watch/unwatch 帧维护，断连按会话清理） */
    private final Map<Long, java.util.Set<String>> roomWatchers = new ConcurrentHashMap<>();

    /** 会话 ID → 会话直引（观战推送寻址，随 add/remove 同步维护） */
    private final Map<String, WebSocketSession> sessionsById = new ConcurrentHashMap<>();

    public void add(Long userId, WebSocketSession session)
    {
        sessionsById.put(session.getId(), session);
        lastActiveBySession.put(session.getId(), System.currentTimeMillis());
        userSessions.compute(userId, (key, sessions) -> {
            Map<String, WebSocketSession> entries = sessions == null ? new ConcurrentHashMap<>() : sessions;
            entries.put(session.getId(), session);
            return entries;
        });
    }

    public void remove(Long userId, String sessionId)
    {
        userSessions.computeIfPresent(userId, (key, sessions) -> {
            sessions.remove(sessionId);
            return sessions.isEmpty() ? null : sessions;
        });
        lastActiveBySession.remove(sessionId);
        sessionsById.remove(sessionId);
        removeAllWatches(sessionId);
    }

    /** 流量已切至新实例。通知客户端立即重连，避免等待心跳超时。 */
    @EventListener(org.springframework.context.event.ContextClosedEvent.class)
    public void closeForRestart()
    {
        userSessions.values().forEach(sessions -> sessions.values().forEach(session -> {
            try
            {
                if (session.isOpen()) session.close(CloseStatus.SERVICE_RESTARTED);
            }
            catch (IOException | RuntimeException ex)
            {
                log.debug("服务切换时连接已关闭，sessionId={}", session.getId(), ex);
            }
        }));
    }

    @EventListener
    public void closeRevokedSessions(LoginSessionsRevoked event)
    {
        Map<String, WebSocketSession> sessions = userSessions.get(event.userId());
        if (sessions == null)
        {
            return;
        }
        for (WebSocketSession session : sessions.values())
        {
            Object userKey = session.getAttributes().get(GameWebSocketAttributes.USER_KEY);
            if (userKey instanceof String key && event.userKeys().contains(key) && session.isOpen())
            {
                try
                {
                    session.close(GameWebSocketHandler.SESSION_REVOKED);
                }
                catch (IOException | RuntimeException exception)
                {
                    log.debug("关闭已失效的游戏连接失败，sessionId={}", session.getId(), exception);
                }
            }
        }
    }

    /** 订阅房间实时帧（重复订阅幂等） */
    public void addWatcher(Long roomId, String sessionId)
    {
        roomWatchers.computeIfAbsent(roomId, key -> ConcurrentHashMap.newKeySet()).add(sessionId);
    }

    public void removeWatcher(Long roomId, String sessionId)
    {
        java.util.Set<String> watchers = roomWatchers.get(roomId);
        if (watchers == null)
        {
            return;
        }
        watchers.remove(sessionId);
        if (watchers.isEmpty())
        {
            roomWatchers.remove(roomId, watchers);
        }
    }

    /** 会话断开时清掉它对全部房间的订阅 */
    private void removeAllWatches(String sessionId)
    {
        roomWatchers.values().forEach(watchers -> watchers.remove(sessionId));
    }

    /** 房间当前观战人数（live 列表与 watch.ack 展示用；按连接计非按人计） */
    public int watcherCount(Long roomId)
    {
        java.util.Set<String> watchers = roomWatchers.get(roomId);
        return watchers == null ? 0 : watchers.size();
    }

    /** 房间观战者用户 ID 集合（去重；一个用户多端订阅算一人）——观战名单接口用 */
    public java.util.Set<Long> watcherUserIds(Long roomId)
    {
        java.util.Set<String> watchers = roomWatchers.get(roomId);
        if (watchers == null || watchers.isEmpty())
        {
            return java.util.Set.of();
        }
        java.util.Set<Long> userIds = new java.util.HashSet<>();
        for (String sessionId : watchers)
        {
            WebSocketSession session = sessionsById.get(sessionId);
            if (session == null)
            {
                continue;
            }
            Object value = session.getAttributes().get(GameWebSocketAttributes.USER_ID);
            if (value instanceof Long userId)
            {
                userIds.add(userId);
            }
            else if (value != null)
            {
                userIds.add(Long.valueOf(value.toString()));
            }
        }
        return userIds;
    }

    /** 向房间观战会话推送（同一消息观战者与对局双方收到相同帧） */
    public void sendToWatchers(Long roomId, String type, Object data)
    {
        java.util.Set<String> watchers = roomWatchers.get(roomId);
        if (watchers == null || watchers.isEmpty())
        {
            return;
        }
        String payload = serialize(type, data);
        for (String sessionId : watchers)
        {
            send(sessionsById.get(sessionId), payload);
        }
    }

    /** 用户在本实例是否至少有一个连接（快速判定，不含活跃度语义） */
    public boolean isOnline(Long userId)
    {
        Map<String, WebSocketSession> sessions = userSessions.get(userId);
        return sessions != null && !sessions.isEmpty();
    }

    public void markActive(String sessionId)
    {
        lastActiveBySession.computeIfPresent(sessionId, (key, value) -> System.currentTimeMillis());
    }

    /** 关闭超过 maxIdleMillis 没有任何入站帧的会话（客户端静默死亡兜底） */
    public int closeIdleSessions(long maxIdleMillis)
    {
        long now = System.currentTimeMillis();
        int closed = 0;
        for (Map<String, WebSocketSession> sessions : userSessions.values())
        {
            for (WebSocketSession session : sessions.values())
            {
                Long lastActive = lastActiveBySession.get(session.getId());
                if (lastActive == null || now - lastActive <= maxIdleMillis)
                {
                    continue;
                }
                try
                {
                    if (session.isOpen())
                    {
                        session.close(CloseStatus.GOING_AWAY.withReason("空闲超时"));
                        closed++;
                    }
                }
                catch (Exception exception)
                {
                    log.debug("关闭空闲游戏会话失败，sessionId={}，reason={}",
                            session.getId(), String.valueOf(exception));
                }
            }
        }
        return closed;
    }

    public int sendToUser(Long userId, String type, Object data)
    {
        Map<String, WebSocketSession> sessions = userSessions.get(userId);
        if (sessions == null || sessions.isEmpty())
        {
            return 0;
        }
        String payload = serialize(type, data);
        int sent = 0;
        for (WebSocketSession session : sessions.values())
        {
            if (send(session, payload))
            {
                sent++;
            }
        }
        return sent;
    }

    public boolean sendToSession(WebSocketSession session, String type, Object data)
    {
        return send(session, serialize(type, data));
    }

    private String serialize(String type, Object data)
    {
        try
        {
            return objectMapper.writeValueAsString(new GameSocketEnvelope(type, data));
        }
        catch (JsonProcessingException exception)
        {
            throw new IllegalStateException("游戏 WebSocket 消息序列化失败", exception);
        }
    }

    private boolean send(WebSocketSession session, String payload)
    {
        if (session == null || !session.isOpen())
        {
            return false;
        }
        try
        {
            // Spring 原生 WebSocketSession 不保证并发发送安全，同一连接内串行写入
            synchronized (session)
            {
                if (!session.isOpen())
                {
                    return false;
                }
                session.sendMessage(new TextMessage(payload));
            }
            return true;
        }
        catch (IOException | RuntimeException exception)
        {
            log.warn("游戏 WebSocket 推送失败，sessionId={}，reason={}",
                    session.getId(), String.valueOf(exception));
            closeQuietly(session);
            return false;
        }
    }

    /** 推送失败立即关闭会话走标准清理，避免僵尸连接每次推送重复失败 */
    private void closeQuietly(WebSocketSession session)
    {
        try
        {
            if (session.isOpen())
            {
                session.close(CloseStatus.SERVER_ERROR);
            }
        }
        catch (Exception ignored)
        {
            // 关闭失败由容器空闲回收兜底
        }
    }
}
