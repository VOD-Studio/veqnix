package com.lxq.cloud.module.im.service;

import com.lxq.cloud.module.im.entity.ImMessage;
import com.lxq.cloud.module.im.entity.ImMessageReaction;
import com.lxq.cloud.module.im.event.ImMessageUpdatedEvent;
import com.lxq.cloud.module.im.federation.ImFederationFailure;
import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.event.ImGroupActionEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.cloud.module.im.mapper.ImMessageReactionMapper;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 单聊与普通群消息的表情回应。
 *
 * <p>返回和推送的结构与跨站群的回应一致，跨站群消息直接转交联邦处理，客户端只需要一套展示逻辑。
 * 回应不产生未读、不进通知，也不改变会话的最后一条消息。</p>
 */
@Service
@RequiredArgsConstructor
public class ImMessageReactionService
{
    /** 与跨站群的回应长度上限一致 */
    private static final int MAX_EMOJI_CODE_POINTS = 64;
    /** 每人在一条消息上最多使用的不同表情数 */
    private static final int MAX_EMOJIS_PER_USER = 20;

    /** 撤回提示、拍一拍、任务和投票卡片、群动态不能回应 */
    private static final Set<Integer> REACTABLE_TYPES = Set.of(
            ImMessageContentValidator.TEXT_MESSAGE_TYPE, ImMessageContentValidator.IMAGE_MESSAGE_TYPE,
            ImMessageContentValidator.VOICE_MESSAGE_TYPE, ImMessageContentValidator.QUOTED_MESSAGE_TYPE,
            ImMessageContentValidator.VIDEO_MESSAGE_TYPE, ImMessageContentValidator.GAME_INVITE_MESSAGE_TYPE,
            ImMessageContentValidator.FILE_MESSAGE_TYPE);

    private final ImMessageReactionMapper reactionMapper;
    private final ImMessageMapper messageMapper;
    private final ImConversationService conversationService;
    private final ImGroupMapper groupMapper;
    private final ImGroupMessageMapper groupMessageMapper;
    private final ImGroupService groupService;
    private final ImGroupMessageService groupMessageService;
    private final ImFederationStore federation;
    private final ApplicationEventPublisher eventPublisher;

    /** 回应单聊消息；提交后推给仍能看到这条消息的双方。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImMessageVO reactDirect(Long userId, Long messageId, String emoji, boolean active)
    {
        requireIds(userId, messageId);
        String value = normalizeEmoji(emoji);
        // 与撤回、删除使用同一把消息行锁，避免给刚撤回的消息留下回应。
        ImMessage message = messageMapper.selectByIdForUpdate(messageId);
        boolean sender = message != null && Objects.equals(message.getSenderId(), userId);
        boolean receiver = message != null && Objects.equals(message.getReceiverId(), userId);
        if ((!sender && !receiver) || !"0".equals(message.getDelFlag())
                || (sender && Boolean.TRUE.equals(message.getSenderHidden()))
                || (receiver && Boolean.TRUE.equals(message.getReceiverHidden())))
        {
            throw new ServiceException("消息不存在或无权访问");
        }
        conversationService.getOwned(message.getConversationId(), userId);
        requireReactable(message.getMsgType());

        boolean changed = write(ImMessageReaction.SOURCE_DIRECT, messageId, userId, value, active);
        ImMessageVO view = ImMessageVO.from(message);
        attachDirect(List.of(view));
        if (changed)
        {
            List<Long> targets = new ArrayList<>(2);
            if (!Boolean.TRUE.equals(message.getSenderHidden())) targets.add(message.getSenderId());
            if (!Boolean.TRUE.equals(message.getReceiverHidden())) targets.add(message.getReceiverId());
            eventPublisher.publishEvent(new ImMessageUpdatedEvent(view, targets.stream().distinct().toList()));
        }
        return view;
    }

    /** 回应群消息；已同步到其他站点的消息转交联邦，其余写入本站并推给能看到它的成员。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupMessageVO reactGroup(Long userId, Long groupId, Long messageId, String emoji, boolean active)
    {
        requireIds(userId, messageId);
        String value = normalizeEmoji(emoji);
        // 与群内撤回、删除、开关联邦串行。
        groupMapper.lockGroup(groupId);
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        ImGroupMessage message = groupMessageMapper.selectVisibleMessage(groupId, messageId, userId, member.getJoinMessageId());
        if (message == null)
        {
            throw new ServiceException("消息不存在或无权访问");
        }
        requireReactable(message.getMsgType());
        if (active && Boolean.TRUE.equals(member.getMuted()))
        {
            throw new ServiceException("你已被禁言，无法回应消息");
        }

        ImGroupMessageVO view = groupMessageService.view(message);
        if (isFederated(view))
        {
            try
            {
                return federation.reactLocal(groupId, messageId, userId, value, active, null, null);
            }
            catch (ImFederationFailure failure)
            {
                throw new ServiceException(failure.getMessage());
            }
        }
        ImFederationStore.Room room = federation.findRoom(groupId);
        if (room != null && room.isReadOnly())
        {
            throw new ServiceException("该联邦群已归档，只能查看历史消息");
        }

        boolean changed = write(ImMessageReaction.SOURCE_GROUP, messageId, userId, value, active);
        attachGroup(List.of(view));
        if (changed)
        {
            ImGroupEventVO event = new ImGroupEventVO();
            event.setGroupId(groupId);
            event.setAction(ImGroupEventVO.ACTION_MESSAGE_UPDATED);
            event.setMessageId(messageId);
            event.setUpdatedMessage(view);
            event.setTime(LocalDateTime.now());
            List<Long> targets = groupMessageMapper.selectVisibleMemberIds(groupId, messageId).stream()
                    .filter(id -> !ImFederationStore.isShadowId(id)).toList();
            eventPublisher.publishEvent(new ImGroupActionEvent(event, targets));
        }
        return view;
    }

    /** 给一页单聊消息补上回应。没有回应时返回空列表，客户端可据此清掉已取消的回应。 */
    public void attachDirect(List<ImMessageVO> messages)
    {
        List<ImMessageVO> targets = messages.stream().filter(message -> isReactable(message.getMsgType())).toList();
        Map<Long, List<ImGroupMessageVO.Reaction>> reactions = load(ImMessageReaction.SOURCE_DIRECT,
                targets.stream().map(ImMessageVO::getMsgId).toList());
        targets.forEach(message -> message.setReactions(reactions.getOrDefault(message.getMsgId(), List.of())));
    }

    /** 给一页群消息补上回应；跨站消息的回应已由联邦填好，保持不变。 */
    public void attachGroup(List<ImGroupMessageVO> messages)
    {
        List<ImGroupMessageVO> targets = messages.stream()
                .filter(message -> isReactable(message.getMsgType()) && !isFederated(message)).toList();
        Map<Long, List<ImGroupMessageVO.Reaction>> reactions = load(ImMessageReaction.SOURCE_GROUP,
                targets.stream().map(ImGroupMessageVO::getMsgId).toList());
        targets.forEach(message -> message.setReactions(reactions.getOrDefault(message.getMsgId(), List.of())));
    }

    private boolean write(int sourceType, Long messageId, Long userId, String emoji, boolean active)
    {
        if (!active)
        {
            return reactionMapper.remove(sourceType, messageId, userId, emoji) > 0;
        }
        if (reactionMapper.add(sourceType, messageId, userId, emoji) == 0)
        {
            return false;
        }
        // 先写后查：重复点同一个表情不受上限影响，超限时整笔回滚。
        if (reactionMapper.countByUser(sourceType, messageId, userId) > MAX_EMOJIS_PER_USER)
        {
            throw new ServiceException("一条消息最多使用" + MAX_EMOJIS_PER_USER + "种表情回应");
        }
        return true;
    }

    private Map<Long, List<ImGroupMessageVO.Reaction>> load(int sourceType, List<Long> messageIds)
    {
        if (messageIds.isEmpty())
        {
            return Map.of();
        }
        Map<Long, Map<String, List<String>>> grouped = new HashMap<>();
        for (ImMessageReaction row : reactionMapper.selectByMessages(sourceType, messageIds))
        {
            grouped.computeIfAbsent(row.getMessageId(), key -> new LinkedHashMap<>())
                    .computeIfAbsent(row.getEmoji(), key -> new ArrayList<>())
                    .add(String.valueOf(row.getUserId()));
        }
        Map<Long, List<ImGroupMessageVO.Reaction>> result = new HashMap<>();
        grouped.forEach((messageId, users) -> result.put(messageId, users.entrySet().stream()
                .map(entry -> new ImGroupMessageVO.Reaction(entry.getKey(), entry.getValue(), null)).toList()));
        return result;
    }

    /** 已进入联邦的消息（含等待确认）只能使用联邦回应，否则其他站点看不到。 */
    private static boolean isFederated(ImGroupMessageVO message)
    {
        return message.getFederationId() != null || "pending".equals(message.getFederationStatus());
    }

    private static boolean isReactable(Integer msgType)
    {
        return msgType != null && REACTABLE_TYPES.contains(msgType);
    }

    private static void requireReactable(Integer msgType)
    {
        if (msgType != null && msgType == ImMessageContentValidator.REVOKED_MESSAGE_TYPE)
        {
            throw new ServiceException("该消息已撤回");
        }
        if (!isReactable(msgType))
        {
            throw new ServiceException("该消息不支持回应");
        }
    }

    private static void requireIds(Long userId, Long messageId)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        if (messageId == null || messageId <= 0)
        {
            throw new ServiceException("消息ID不合法");
        }
    }

    private static String normalizeEmoji(String emoji)
    {
        String value = emoji == null ? "" : emoji.strip();
        if (value.isEmpty() || value.codePointCount(0, value.length()) > MAX_EMOJI_CODE_POINTS
                || value.codePoints().anyMatch(Character::isISOControl))
        {
            throw new ServiceException("消息回应无效");
        }
        return value;
    }
}
