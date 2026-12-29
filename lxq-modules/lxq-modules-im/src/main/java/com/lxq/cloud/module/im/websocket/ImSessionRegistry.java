package com.lxq.cloud.module.im.websocket;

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
 * 当前服务实例上的 WebSocket 多连接注册表。
 *
 * @author lxq
 */
@Component
@RequiredArgsConstructor
public class ImSessionRegistry
{
    private static final Logger log = LoggerFactory.getLogger(ImSessionRegistry.class);

    private final ObjectMapper objectMapper;

    private final Map<Long, Map<String, WebSocketSession>> userSessions = new ConcurrentHashMap<>();

    /** 会话最近入站活跃时间（sessionId → epoch ms）：连接/收到任意帧时刷新，空闲清扫判死依据 */
    private final Map<String, Long> lastActiveBySession = new ConcurrentHashMap<>();

    public void add(Long userId, WebSocketSession session)
    {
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
            Object userKey = session.getAttributes().get(ImWebSocketAttributes.USER_KEY);
            if (userKey instanceof String key && event.userKeys().contains(key) && session.isOpen())
            {
                try
                {
                    session.close(ImWebSocketHandler.SESSION_REVOKED);
                }
                catch (IOException | RuntimeException exception)
                {
                    log.debug("关闭已失效的聊天连接失败，sessionId={}", session.getId(), exception);
                }
            }
        }
    }

    /** 收到任意入站帧（心跳/消息/已读）即视为活跃。 */
    public void markActive(String sessionId)
    {
        lastActiveBySession.computeIfPresent(sessionId, (key, value) -> System.currentTimeMillis());
    }

    /**
     * 关闭超过 maxIdleMillis 没有任何入站帧的会话（客户端静默死亡——断网/休眠不发 close 帧）。
     * 显式 close 走标准 afterConnectionClosed，注册表/在线状态随之清理。
     *
     * @return 关闭的会话数
     */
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
                    log.debug("关闭空闲会话失败，sessionId={}，reason={}",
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

    public void broadcast(String type, Object data)
    {
        String payload = serialize(type, data);
        userSessions.values().forEach(sessions ->
                sessions.values().forEach(session -> send(session, payload)));
    }

    private String serialize(String type, Object data)
    {
        try
        {
            return objectMapper.writeValueAsString(new ImSocketEnvelope(type, data));
        }
        catch (JsonProcessingException exception)
        {
            throw new IllegalStateException("WebSocket 消息序列化失败", exception);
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
            // Spring 原生 WebSocketSession 不保证并发发送安全，同一连接内串行写入。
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
            log.warn("WebSocket 推送失败，sessionId={}，reason={}",
                    session.getId(), String.valueOf(exception));
            closeQuietly(session);
            return false;
        }
    }

    /**
     * 推送失败（客户端断网/休眠后 TCP 半开）立即关闭会话，走标准 afterConnectionClosed
     * 清理注册表与在线状态——否则僵尸会话留在表里，每次推送都重复失败。
     */
    private void closeQuietly(WebSocketSession session)
    {
        try
        {
            if (session.isOpen())
            {
                session.close(org.springframework.web.socket.CloseStatus.SERVER_ERROR);
            }
        }
        catch (Exception ignored)
        {
            // 关闭失败由容器空闲回收（90s 无入站帧）兜底
        }
    }
}
