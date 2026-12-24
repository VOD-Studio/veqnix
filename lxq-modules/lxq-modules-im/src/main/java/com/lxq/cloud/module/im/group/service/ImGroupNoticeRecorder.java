package com.lxq.cloud.module.im.group.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.event.ImGroupMessageCreatedEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 持久化群聊动态系统消息（msg_type=12）并实时推送给在群本地成员。
 *
 * <p>不增加未读红点计数（避免常规群资料/成员变动刷屏未读），但同步推进群最新消息指针
 * 并广播实时消息事件，使聊天时间线与群聊「历史动态」保持一致。</p>
 */
@Component
@RequiredArgsConstructor
public class ImGroupNoticeRecorder
{
    private final ObjectMapper objectMapper;
    private final ImGroupMapper groupMapper;
    private final ImGroupMessageMapper messageMapper;
    private final ApplicationEventPublisher eventPublisher;

    public ImGroupMessageVO record(Long groupId, Long senderId, String action,
                                   Long actorId, String actorName,
                                   Long targetId, String targetName,
                                   String detail, List<Long> recipients)
    {
        if (groupId == null || groupId <= 0 || action == null || action.isBlank())
        {
            return null;
        }
        long resolvedSender = senderId != null && senderId > 0
                ? senderId
                : (actorId != null && actorId > 0 ? actorId : (targetId != null && targetId > 0 ? targetId : 0L));
        if (resolvedSender <= 0)
        {
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        ImGroupMessage message = new ImGroupMessage();
        message.setClientMsgId("notice-" + UUID.randomUUID());
        message.setGroupId(groupId);
        message.setSenderId(resolvedSender);
        message.setContent(ImGroupNoticeContent.encode(objectMapper, action, actorId, actorName, targetId, targetName, detail));
        message.setMsgType(ImMessageContentValidator.GROUP_NOTICE_MESSAGE_TYPE);
        message.setMentionJson("");
        message.setSenderHidden(false);
        message.setDelFlag("0");
        message.setSendTime(now);
        message.setUpdateTime(now);
        messageMapper.insert(message);
        groupMapper.updateAfterMessage(groupId, message.getId(), now);

        ImGroupMessageVO view = ImGroupMessageVO.from(message);
        List<Long> localRecipients = recipients == null ? List.of() : recipients.stream()
                .filter(id -> id != null && !ImFederationStore.isShadowId(id))
                .distinct()
                .toList();
        if (!localRecipients.isEmpty())
        {
            eventPublisher.publishEvent(new ImGroupMessageCreatedEvent(view, localRecipients));
        }
        return view;
    }
}
