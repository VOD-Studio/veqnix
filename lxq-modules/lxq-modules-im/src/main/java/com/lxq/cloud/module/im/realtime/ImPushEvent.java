package com.lxq.cloud.module.im.realtime;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.lxq.cloud.module.im.collab.vo.ImCollabEventVO;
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
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * im-service 实例间 Redis 推送事件。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImPushEvent
{
    private Long targetUserId;

    private String type;

    private ImMessageVO message;

    private ImReceiptVO receipt;

    private ImPresenceVO presence;

    private ImNotifyVO notify;

    private ImGroupMessageVO groupMessage;

    private ImGroupEventVO groupEvent;

    private ImPatVO pat;

    private ImTypingVO typing;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private ImVisibilityVO visibility;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private ImConversationPinVO conversationPin;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private ImCollabEventVO collabEvent;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Map<String, Object> invalidation;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private ImConversationNotifyVO conversationNotify;

    public static ImPushEvent message(Long targetUserId, ImMessageVO message)
    {
        return new ImPushEvent(targetUserId, "message", message, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /** 已有单聊消息的附加内容变化；不能用 message 类型，否则会被当成新消息标记送达。 */
    public static ImPushEvent messageUpdated(Long targetUserId, ImMessageVO message)
    {
        ImPushEvent event = message(targetUserId, message);
        event.setType("message_updated");
        return event;
    }

    public static ImPushEvent receipt(Long targetUserId, ImReceiptVO receipt)
    {
        return new ImPushEvent(targetUserId, "receipt", null, receipt, null, null, null, null, null, null, null, null, null, null, null);
    }

    public static ImPushEvent presence(ImPresenceVO presence)
    {
        return new ImPushEvent(null, "presence", null, null, presence, null, null, null, null, null, null, null, null, null, null);
    }

    public static ImPushEvent notify(Long targetUserId, ImNotifyVO notify)
    {
        return new ImPushEvent(targetUserId, "notify", null, null, null, notify, null, null, null, null, null, null, null, null, null);
    }

    public static ImPushEvent groupMessage(Long targetUserId, ImGroupMessageVO groupMessage)
    {
        return new ImPushEvent(targetUserId, "group_message", null, null, null, null, groupMessage, null, null, null, null, null, null, null, null);
    }

    public static ImPushEvent groupEvent(Long targetUserId, ImGroupEventVO groupEvent)
    {
        return new ImPushEvent(targetUserId, "group_event", null, null, null, null, null, groupEvent, null, null, null, null, null, null, null);
    }

    public static ImPushEvent pat(Long targetUserId, ImPatVO pat)
    {
        return new ImPushEvent(targetUserId, "pat", null, null, null, null, null, null, pat, null, null, null, null, null, null);
    }

    public static ImPushEvent typing(Long targetUserId, ImTypingVO typing)
    {
        return new ImPushEvent(targetUserId, "typing", null, null, null, null, null, null, null, typing, null, null, null, null, null);
    }

    public static ImPushEvent visibility(Long targetUserId, ImVisibilityVO visibility)
    {
        return new ImPushEvent(targetUserId, "visibility_changed", null, null, null, null, null, null, null, null, visibility, null, null, null, null);
    }

    public static ImPushEvent conversationPin(Long targetUserId, ImConversationPinVO pin)
    {
        return new ImPushEvent(targetUserId, "conversation_pin", null, null, null, null, null, null, null, null, null, pin, null, null, null);
    }

    public static ImPushEvent conversationNotify(Long targetUserId, ImConversationNotifyVO state)
    {
        ImPushEvent event = new ImPushEvent();
        event.setTargetUserId(targetUserId);
        event.setType("conversation_notify");
        event.setConversationNotify(state);
        return event;
    }

    public static ImPushEvent collab(Long targetUserId, ImCollabEventVO collabEvent)
    {
        return new ImPushEvent(targetUserId, "collab_event", null, null, null, null, null, null, null, null, null, null, collabEvent, null, null);
    }

    static ImPushEvent invalidation(String type, Map<String, Object> keys)
    {
        ImPushEvent event = new ImPushEvent();
        event.setType(type);
        event.setInvalidation(keys);
        return event;
    }
}
