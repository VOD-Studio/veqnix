package com.lxq.cloud.module.im.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.cloud.module.im.service.ImMessageService;
import com.lxq.cloud.module.im.vo.ImReceiptVO;
import com.lxq.cloud.module.im.websocket.ImSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Redis 实时事件订阅器。
 *
 * @author lxq
 */
@Component
@RequiredArgsConstructor
public class ImRedisSubscriber implements MessageListener
{
    private static final Logger log = LoggerFactory.getLogger(ImRedisSubscriber.class);

    private final ObjectMapper objectMapper;
    private final ImSessionRegistry sessionRegistry;
    private final ImMessageMapper messageMapper;
    private final ImRealtimePublisher realtimePublisher;
    private final ImUnreadSignals unreadSignals;

    @Override
    public void onMessage(Message redisMessage, byte[] pattern)
    {
        try
        {
            ImPushEvent event = objectMapper.readValue(
                    new String(redisMessage.getBody(), StandardCharsets.UTF_8), ImPushEvent.class);
            switch (event.getType())
            {
                case "message", "group_message", "group_event", "visibility_changed", "unread_changed",
                     "conversation_notify" ->
                        unreadSignals.changed(event.getTargetUserId());
            }
            switch (event.getType())
            {
                case "unread_changed" -> { /* 仅唤醒未读订阅，不向网页发送额外帧。 */ }
                case "message" -> dispatchMessage(event);
                // 单聊消息的回应变化：纯投递，不走 dispatchMessage，避免误标送达
                case "message_updated" -> sessionRegistry.sendToUser(
                        event.getTargetUserId(), "message_updated", event.getMessage());
                case "receipt" -> sessionRegistry.sendToUser(
                        event.getTargetUserId(), "receipt", event.getReceipt());
                case "presence" -> sessionRegistry.broadcast("presence", event.getPresence());
                case "appearance_changed", "profile_changed" ->
                        sessionRegistry.broadcast(event.getType(), event.getInvalidation());
                // 站内通知：仅投递在线设备，无送达回执与离线补推（离线由登录后 unread/count 兜底）
                case "notify" -> sessionRegistry.sendToUser(
                        event.getTargetUserId(), "notify", event.getNotify());
                // 群消息/群变更：纯投递在线设备。严禁并入 dispatchMessage——
                // 它会按 receiver_id 把 markDelivered 打到 im_message 表，
                // im_group_message 与 im_message 是两套自增 id，混用会跨表污染单聊数据
                case "group_message" -> sessionRegistry.sendToUser(
                        event.getTargetUserId(), "group_message", event.getGroupMessage());
                case "group_event" -> sessionRegistry.sendToUser(
                        event.getTargetUserId(), "group_event", event.getGroupEvent());
                // 拍一拍：不落库的即时提醒，仅投递目标在线设备
                case "pat" -> sessionRegistry.sendToUser(
                        event.getTargetUserId(), "pat", event.getPat());
                // 输入中提示：不落库的瞬态提示，仅投递目标在线设备
                case "typing" -> sessionRegistry.sendToUser(
                        event.getTargetUserId(), "typing", event.getTyping());
                case "visibility_changed" -> sessionRegistry.sendToUser(
                        event.getTargetUserId(), "visibility_changed", event.getVisibility());
                case "conversation_pin" -> sessionRegistry.sendToUser(
                        event.getTargetUserId(), "conversation_pin", event.getConversationPin());
                case "conversation_notify" -> sessionRegistry.sendToUser(
                        event.getTargetUserId(), "conversation_notify", event.getConversationNotify());
                // 群协作（任务确认/提醒、投票进度/截止）：纯投递在线设备，离线由详情接口兜底
                case "collab_event" -> sessionRegistry.sendToUser(
                        event.getTargetUserId(), "collab_event", event.getCollabEvent());
                default -> log.warn("忽略未知即时消息事件，type={}", event.getType());
            }
        }
        catch (Exception exception)
        {
            log.error("处理即时消息 Redis 事件失败", exception);
        }
    }

    private void dispatchMessage(ImPushEvent event)
    {
        if (event.getMessage() == null || event.getTargetUserId() == null)
        {
            return;
        }
        int sent = sessionRegistry.sendToUser(event.getTargetUserId(), "message", event.getMessage());
        if (sent > 0 && Objects.equals(event.getTargetUserId(), event.getMessage().getReceiverId())
                && messageMapper.markDelivered(event.getMessage().getMsgId(), event.getTargetUserId()) > 0)
        {
            realtimePublisher.publishReceipt(event.getMessage().getSenderId(),
                    new ImReceiptVO(event.getMessage().getConversationId(), event.getMessage().getMsgId(),
                            ImMessageService.STATUS_DELIVERED, LocalDateTime.now()));
        }
    }
}
