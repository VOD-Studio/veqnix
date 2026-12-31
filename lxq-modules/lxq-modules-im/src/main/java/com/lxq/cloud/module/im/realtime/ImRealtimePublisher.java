package com.lxq.cloud.module.im.realtime;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.collab.vo.ImCollabEventVO;
import com.lxq.cloud.module.im.event.ImAppearanceChangedEvent;
import com.lxq.cloud.module.im.event.ImUnreadChanged;
import org.springframework.transaction.event.TransactionalEventListener;
import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.notify.vo.ImNotifyVO;
import com.lxq.cloud.module.im.vo.ImConversationNotifyVO;
import com.lxq.cloud.module.im.vo.ImConversationPinVO;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.cloud.module.im.vo.ImPatVO;
import com.lxq.cloud.module.im.vo.ImPresenceVO;
import com.lxq.cloud.module.im.vo.ImReceiptVO;
import com.lxq.cloud.module.im.vo.ImTypingVO;
import com.lxq.cloud.module.im.vo.ImVisibilityVO;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 通过 Redis Pub/Sub 将推送事件广播到全部 im-service 实例。
 *
 * @author lxq
 */
@Component
@RequiredArgsConstructor
public class ImRealtimePublisher
{
    public static final String CHANNEL = "im:realtime:events";

    private static final Logger log = LoggerFactory.getLogger(ImRealtimePublisher.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    @TransactionalEventListener
    public void unreadChanged(ImUnreadChanged change)
    {
        ImPushEvent event = new ImPushEvent();
        event.setType("unread_changed");
        event.setTargetUserId(change.userId());
        publish(event);
    }

    public void publishMessage(Long targetUserId, ImMessageVO message)
    {
        publish(ImPushEvent.message(targetUserId, message));
    }

    /** 单聊消息的回应变化：仅投递在线设备，离线由历史接口兜底。 */
    public void publishMessageUpdated(Long targetUserId, ImMessageVO message)
    {
        publish(ImPushEvent.messageUpdated(targetUserId, message));
    }

    public void publishReceipt(Long targetUserId, ImReceiptVO receipt)
    {
        publish(ImPushEvent.receipt(targetUserId, receipt));
    }

    public void publishPresence(Long userId, boolean online, boolean away)
    {
        publish(ImPushEvent.presence(new ImPresenceVO(userId, online, away)));
    }

    /** 群协作事件（任务确认/提醒、投票进度/截止）逐目标投递。 */
    public void publishCollab(Long targetUserId, ImCollabEventVO collabEvent)
    {
        publish(ImPushEvent.collab(targetUserId, collabEvent));
    }

    public void publishNotify(Long targetUserId, ImNotifyVO notify)
    {
        publish(ImPushEvent.notify(targetUserId, notify));
    }

    public void publishGroupMessage(Long targetUserId, ImGroupMessageVO message)
    {
        publish(ImPushEvent.groupMessage(targetUserId, message));
    }

    public void publishGroupEvent(Long targetUserId, ImGroupEventVO groupEvent)
    {
        publish(ImPushEvent.groupEvent(targetUserId, groupEvent));
    }

    /** 拍一拍：仅投递目标在线设备（不落库，即时语义）。 */
    public void publishPat(Long targetUserId, ImPatVO pat)
    {
        publish(ImPushEvent.pat(targetUserId, pat));
    }

    /** 对方正在输入：仅投递目标在线设备（不落库，瞬态提示语义）。 */
    public void publishTyping(Long targetUserId, ImTypingVO typing)
    {
        publish(ImPushEvent.typing(targetUserId, typing));
    }

    public void publishVisibility(Long targetUserId, ImVisibilityVO visibility)
    {
        publish(ImPushEvent.visibility(targetUserId, visibility));
    }

    public void publishConversationPin(Long targetUserId, ImConversationPinVO pin)
    {
        publish(ImPushEvent.conversationPin(targetUserId, pin));
    }

    public void publishConversationNotify(Long targetUserId, ImConversationNotifyVO state)
    {
        publish(ImPushEvent.conversationNotify(targetUserId, state));
    }

    public void publishAppearanceChanged(ImAppearanceChangedEvent event)
    {
        Map<String, Object> keys = event.userId() == null
                ? Map.of("catalog", true)
                : Map.of("userId", event.userId().toString());
        publish(ImPushEvent.invalidation("appearance_changed", keys));
    }

    public void publishProfileChanged(Long userId)
    {
        publish(ImPushEvent.invalidation("profile_changed", Map.of("userId", userId.toString())));
    }

    private void publish(ImPushEvent event)
    {
        try
        {
            redisTemplate.convertAndSend(CHANNEL, objectMapper.writeValueAsString(event));
        }
        catch (JsonProcessingException exception)
        {
            throw new IllegalStateException("即时消息事件序列化失败", exception);
        }
        catch (RuntimeException exception)
        {
            // 数据库已经是消息事实来源；Redis 短暂异常时由离线同步补偿。
            log.error("即时消息事件发布失败，type={}，targetUserId={}",
                    event.getType(), event.getTargetUserId());
        }
    }
}
