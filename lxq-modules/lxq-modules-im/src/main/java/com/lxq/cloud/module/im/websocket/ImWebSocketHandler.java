package com.lxq.cloud.module.im.websocket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.dto.ReadGroupRequest;
import com.lxq.cloud.module.im.group.dto.SendGroupMessageRequest;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.group.service.ImFederationControlClient;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.group.vo.ImGroupReadAckVO;
import com.lxq.cloud.module.im.service.ImOnlineService;
import com.lxq.cloud.module.im.dto.ReadMessagesRequest;
import com.lxq.cloud.module.im.dto.SendMessageRequest;
import com.lxq.cloud.module.im.dto.TypingRequest;
import com.lxq.cloud.module.im.realtime.ImRealtimePublisher;
import com.lxq.cloud.module.im.service.ImConversationService;
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.cloud.module.im.service.ImOfflineMessageService;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.vo.ImReceiptVO;
import com.lxq.cloud.module.im.vo.ImTypingVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.SubProtocolCapable;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 即时聊天原生 WebSocket 处理器。
 *
 * @author lxq
 */
@Component
@RequiredArgsConstructor
public class ImWebSocketHandler extends TextWebSocketHandler implements SubProtocolCapable
{
    private static final Logger log = LoggerFactory.getLogger(ImWebSocketHandler.class);

    private static final int MAX_SOCKET_PAYLOAD = 8192;

    /** 会话空闲回收阈值（毫秒）：与 ImOnlineService 在线键 TTL 同为 90 秒 */
    private static final long IDLE_TIMEOUT_MS = 90_000;

    /** 输入中帧服务端节流下限（毫秒）：客户端约 2.5 秒一报，这里再兜一道防恶意刷屏 */
    private static final long TYPING_MIN_INTERVAL_MS = 1_000;
    private static final String GROUP_TYPING_AT = "im.groupTypingAt";

    private final ObjectMapper objectMapper;
    private final ImSessionRegistry sessionRegistry;
    private final ImOnlineService onlineService;
    private final ImMessageService messageService;
    private final ImGroupMessageService groupMessageService;
    private final ImOfflineMessageService offlineMessageService;
    private final ImConversationService conversationService;
    private final ImRealtimePublisher realtimePublisher;
    private final ImFederationStore federation;
    private final ImFederationControlClient federationControl;
    private final com.lxq.common.security.service.TokenService tokenService;

    /** 登录会话已被删除（退出登录/重置密码踢下线）时的关闭码；4000/4001 已被前端用作心跳超时/认证响应超时 */
    static final CloseStatus SESSION_REVOKED = new CloseStatus(4003, "登录已失效");


    /** 输入中帧节流表（from:to → 上次到达时间）：瞬态提示量级小，条目随会话对自然有界，不做清理 */
    private final Map<String, Long> typingLastSeen = new ConcurrentHashMap<>();

    @Override
    public List<String> getSubProtocols()
    {
        return List.of(ImHandshakeInterceptor.SUB_PROTOCOL);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException
    {
        Long userId = userId(session);
        applyIdleTimeout(session);
        sessionRegistry.add(userId, session);
        // 握手与登记之间可能发生改密，登记后再校验才能覆盖这段时间。
        if (closeIfSessionRevoked(session))
        {
            return;
        }
        sessionRegistry.sendToSession(session, "ready",
                Map.of("userId", userId, "serverTime", LocalDateTime.now().toString()));
        publishChange(userId, onlineService.heartbeat(userId, session.getId(), true));
        offlineMessageService.sync(userId);
        log.info("聊天 WebSocket 已连接，userId={}，sessionId={}", userId, session.getId());
    }

    /**
     * 服务端空闲回收：90 秒内没有任何入站帧（客户端心跳 25s 一拍，后台标签页限流后约 60s 一拍，
     * 都在阈值内）即由容器关闭连接——客户端静默死亡（断网/休眠不发 close 帧）时不再悬空等推送才炸，
     * 而是走标准 afterConnectionClosed 清理注册表与在线状态（与 Redis 在线键 90s TTL 同步）。
     */
    private void applyIdleTimeout(WebSocketSession session)
    {
        try
        {
            if (session instanceof org.springframework.web.socket.adapter.standard.StandardWebSocketSession standard)
            {
                standard.getNativeSession().setMaxIdleTimeout(IDLE_TIMEOUT_MS);
                log.info("WS 空闲回收已启用，sessionId={}，native={}",
                        session.getId(), standard.getNativeSession().getClass().getName());
                return;
            }
            log.info("WS 会话非 StandardWebSocketSession，空闲回收跳过，actual={}",
                    session.getClass().getName());
        }
        catch (RuntimeException exception)
        {
            log.warn("WS 空闲回收设置失败，sessionId={}，reason={}",
                    session.getId(), String.valueOf(exception));
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception
    {
        sessionRegistry.markActive(session.getId());
        if (message.getPayloadLength() > MAX_SOCKET_PAYLOAD)
        {
            session.close(CloseStatus.POLICY_VIOLATION.withReason("消息体过大"));
            return;
        }
        if (closeIfSessionRevoked(session))
        {
            return;
        }
        try
        {
            JsonNode root = objectMapper.readTree(message.getPayload());
            String type = root.path("type").asText("");
            switch (type)
            {
                case "heartbeat" -> heartbeat(session, root.path("data").path("foreground").asBoolean(true));
                case "message" -> sendMessage(session, root.path("data"));
                case "read" -> markRead(session, root.path("data"));
                case "group_message" -> sendGroupMessage(session, root.path("data"));
                case "group_read" -> markGroupRead(session, root.path("data"));
                case "typing" -> handleTyping(session, root.path("data"));
                case "group_typing" -> handleGroupTyping(session, root.path("data"));
                default -> sessionRegistry.sendToSession(session, "error",
                        Map.of("code", 400, "message", "不支持的消息类型"));
            }
        }
        catch (ServiceException exception)
        {
            sessionRegistry.sendToSession(session, "error",
                    Map.of("code", 400, "message", exception.getMessage()));
        }
        catch (com.fasterxml.jackson.core.JsonProcessingException exception)
        {
            sessionRegistry.sendToSession(session, "error",
                    Map.of("code", 400, "message", "WebSocket 消息格式不正确"));
        }
        catch (RuntimeException exception)
        {
            log.error("处理聊天 WebSocket 消息失败，userId={}，type={}", userId(session),
                    safeType(message.getPayload()));
            sessionRegistry.sendToSession(session, "error",
                    Map.of("code", 500, "message", "消息处理失败，请稍后重试"));
        }
    }

    private boolean closeIfSessionRevoked(WebSocketSession session) throws IOException
    {
        Object expires = session.getAttributes().get(ImWebSocketAttributes.ACCESS_EXPIRES);
        if (expires instanceof Long deadline && System.currentTimeMillis() >= deadline)
        {
            if (session.isOpen()) session.close(new CloseStatus(4001, "请重新握手"));
            return true;
        }
        Object userKey = session.getAttributes().get(ImWebSocketAttributes.USER_KEY);
        if (userKey instanceof String key && !tokenService.isSessionAlive(key))
        {
            if (session.isOpen())
            {
                session.close(SESSION_REVOKED);
            }
            return true;
        }
        return false;
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception
    {
        // 带上异常类型与原因（常见：客户端断网/休眠后 TCP 半开，写入 Broken pipe）便于排查断连来源
        log.warn("聊天 WebSocket 传输异常，sessionId={}，reason={}",
                session.getId(), String.valueOf(exception));
        if (session.isOpen())
        {
            session.close(CloseStatus.SERVER_ERROR);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status)
    {
        Long userId = userId(session);
        sessionRegistry.remove(userId, session.getId());
        publishChange(userId, onlineService.disconnect(userId, session.getId()));
        log.info("聊天 WebSocket 已断开，userId={}，sessionId={}，code={}",
                userId, session.getId(), status.getCode());
    }

    private void publishChange(Long userId, ImOnlineService.Change change)
    {
        if (change == ImOnlineService.Change.NONE) return;
        boolean online = change == ImOnlineService.Change.ONLINE;
        realtimePublisher.publishPresence(userId, online, change == ImOnlineService.Change.AWAY);
        publishFederatedPresence(userId, online);
    }

    private void heartbeat(WebSocketSession session, boolean foreground)
    {
        Long userId = userId(session);
        ImOnlineService.Change change = onlineService.heartbeat(userId, session.getId(), foreground);
        publishChange(userId, change);
        // 手机可能在进入后台后立即冻结。即使下一次心跳没有到达，宽限期结束也复核所有设备。
        if (foreground)
        {
            session.getAttributes().remove("imBackground");
        }
        else if (session.getAttributes().putIfAbsent("imBackground", Boolean.TRUE) == null)
        {
            java.util.concurrent.CompletableFuture.delayedExecutor(60, java.util.concurrent.TimeUnit.SECONDS)
                    .execute(() -> publishChange(userId, onlineService.check(userId)));
        }
        sessionRegistry.sendToSession(session, "heartbeat_ack",
                Map.of("serverTime", LocalDateTime.now().toString()));
        if (change == ImOnlineService.Change.NONE && foreground) publishFederatedPresence(userId, true);
    }

    private void publishFederatedPresence(long userId, boolean active)
    {
        try
        {
            if (federationControl.available() && federation.allowPresence(userId))
            {
                federationControl.sendEphemeral(null, userId, "presence", active, 90000);
            }
        }
        catch (RuntimeException exception)
        {
            log.debug("联邦在线状态本次未发送", exception);
        }
    }

    private void handleGroupTyping(WebSocketSession session, JsonNode data)
    {
        long groupId = data.path("groupId").asLong();
        long senderId = userId(session);
        if (groupId <= 0 || !federation.isEnabled()) return;
        long now = System.currentTimeMillis();
        Object previous = session.getAttributes().get(GROUP_TYPING_AT);
        if (previous instanceof Long at && now - at < TYPING_MIN_INTERVAL_MS) return;
        session.getAttributes().put(GROUP_TYPING_AT, now);
        try
        {
            if (federation.localTyping(groupId, senderId))
            {
                federationControl.sendEphemeral(groupId, senderId, "typing", true, 4000);
            }
        }
        catch (RuntimeException exception)
        {
            log.debug("联邦输入状态本次未发送", exception);
        }
    }

    private void sendMessage(WebSocketSession session, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        SendMessageRequest request = objectMapper.treeToValue(data, SendMessageRequest.class);
        ImMessageVO result = messageService.send(userId(session), request);
        sessionRegistry.sendToSession(session, "message_ack", result);
    }

    private void markRead(WebSocketSession session, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        ReadMessagesRequest request = objectMapper.treeToValue(data, ReadMessagesRequest.class);
        ImReceiptVO receipt = messageService.markRead(userId(session), request);
        sessionRegistry.sendToSession(session, "read_ack", receipt);
    }

    private void sendGroupMessage(WebSocketSession session, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        SendGroupMessageRequest request = objectMapper.treeToValue(data, SendGroupMessageRequest.class);
        ImGroupMessageVO result = groupMessageService.send(userId(session), request);
        sessionRegistry.sendToSession(session, "group_message_ack", result);
    }

    private void markGroupRead(WebSocketSession session, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        ReadGroupRequest request = objectMapper.treeToValue(data, ReadGroupRequest.class);
        ImGroupReadAckVO ack = groupMessageService.markRead(userId(session), request.getGroupId());
        sessionRegistry.sendToSession(session, "group_read_ack", ack);
    }

    /**
     * 「对方正在输入」上行帧（仅单聊，2026-09-14）：瞬态提示不落库、不回 ack。
     * 一切不合法输入（含两人尚无会话——对方不可能开着该聊天窗）都静默忽略：
     * 若回 error 帧，前端会把 error 当作待确认消息的失败信号误伤刚发出的消息。
     */
    private void handleTyping(WebSocketSession session, JsonNode data)
            throws com.fasterxml.jackson.core.JsonProcessingException
    {
        TypingRequest request = objectMapper.treeToValue(data, TypingRequest.class);
        Long senderId = userId(session);
        if (request.getReceiverId() == null || request.getReceiverId() <= 0
                || request.getReceiverId().equals(senderId))
        {
            return;
        }
        if (!typingRateAllow(senderId, request.getReceiverId()))
        {
            return;
        }
        // 两人确有会话才转发（只读查询，不创建）——防止向任意陌生用户刷输入提示
        Long conversationId = conversationService.findConversationId(senderId, request.getReceiverId());
        if (conversationId == null)
        {
            return;
        }
        realtimePublisher.publishTyping(request.getReceiverId(), new ImTypingVO(conversationId, senderId));
    }

    /** 输入中帧服务端节流：同一发送对 1 秒内多次到达只放行首帧（记最后到达时间而非放行时间）。 */
    private boolean typingRateAllow(Long senderId, Long receiverId)
    {
        long now = System.currentTimeMillis();
        Long previous = typingLastSeen.put(senderId + ":" + receiverId, now);
        return previous == null || now - previous >= TYPING_MIN_INTERVAL_MS;
    }

    private String safeType(String payload)
    {
        try
        {
            return objectMapper.readTree(payload).path("type").asText("unknown");
        }
        catch (com.fasterxml.jackson.core.JsonProcessingException ignored)
        {
            return "unknown";
        }
    }

    private Long userId(WebSocketSession session)
    {
        Object value = session.getAttributes().get(ImWebSocketAttributes.USER_ID);
        if (value instanceof Long userId)
        {
            return userId;
        }
        if (value != null)
        {
            return Long.valueOf(value.toString());
        }
        throw new IllegalStateException("WebSocket 会话缺少认证用户");
    }
}
