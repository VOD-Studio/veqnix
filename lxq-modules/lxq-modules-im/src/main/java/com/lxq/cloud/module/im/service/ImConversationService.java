package com.lxq.cloud.module.im.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lxq.cloud.module.im.bot.service.ImGlobalBotService;
import com.lxq.cloud.module.im.entity.ImConversation;
import com.lxq.cloud.module.im.event.ImConversationNotifyChangedEvent;
import com.lxq.cloud.module.im.event.ImConversationPinChangedEvent;
import com.lxq.cloud.module.im.event.ImVisibilityChangedEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.mapper.ImConversationMapper;
import com.lxq.cloud.module.im.vo.ImConversationNotifyVO;
import com.lxq.cloud.module.im.vo.ImConversationPinVO;
import com.lxq.cloud.module.im.vo.ImConversationVO;
import com.lxq.cloud.module.im.vo.ImUnreadCount;
import com.lxq.cloud.module.im.vo.ImUnreadVO;
import com.lxq.cloud.module.im.vo.ImNotificationPreview;
import com.lxq.cloud.module.im.vo.ImVisibilityVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一对一会话服务。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class ImConversationService
{
    private final ImConversationMapper conversationMapper;
    private final ImUserService userService;
    private final ImOnlineService onlineService;
    private final ImGroupService groupService;
    private final ImGroupMessageMapper groupMessageMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired(required = false)
    private ImGlobalBotService globalBotService;

    private boolean resolvePeerOnline(ImConversationVO view, Set<Long> onlineIds)
    {
        boolean isBot = view.isPeerBot()
                || (globalBotService != null && globalBotService.isGlobalBotUserId(view.getPeerUserId()));
        if (isBot)
        {
            view.setPeerBot(true);
            return globalBotService == null || globalBotService.isGlobalBotEnabled();
        }
        return onlineIds != null ? onlineIds.contains(view.getPeerUserId())
                : onlineService.isOnline(view.getPeerUserId());
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImConversationVO createOrGet(Long currentUserId, Long targetUserId)
    {
        ImConversation conversation = getOrCreateEntity(currentUserId, targetUserId);
        updateVisibility(currentUserId, conversation.getId(), false);
        ImConversationVO view = conversationMapper.selectConversationForUser(currentUserId, conversation.getId());
        if (view == null)
        {
            throw new ServiceException("会话创建成功但读取失败");
        }
        view.setOnline(resolvePeerOnline(view, null));
        return view;
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void hideConversation(Long userId, Long conversationId)
    {
        getOwned(conversationId, userId);
        updateVisibility(userId, conversationId, true);
    }

    private void updateVisibility(Long userId, Long conversationId, boolean hidden)
    {
        if (conversationMapper.setHiddenForUser(conversationId, userId, hidden) > 0)
        {
            eventPublisher.publishEvent(new ImVisibilityChangedEvent(userId,
                    new ImVisibilityVO(conversationId, null, null, hidden)));
        }
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImConversationVO setPinned(Long userId, Long conversationId, boolean pinned)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        if (conversationId == null || conversationId <= 0)
        {
            throw new ServiceException("会话ID不合法");
        }
        boolean changed = conversationMapper.setPinnedForUser(conversationId, userId, pinned) > 0;
        ImConversationVO view = conversationMapper.selectConversationForUser(userId, conversationId);
        if (view == null)
        {
            throw new ServiceException("会话不存在或无权访问");
        }
        view.setOnline(resolvePeerOnline(view, null));
        if (changed)
        {
            eventPublisher.publishEvent(new ImConversationPinChangedEvent(userId,
                    new ImConversationPinVO(conversationId, null, view.getPinnedAt())));
        }
        return view;
    }

    /** 本人对该会话的免打扰偏好，对方不受影响也不会得知。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImConversationVO setNotifyMuted(Long userId, Long conversationId, boolean muted)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        if (conversationId == null || conversationId <= 0)
        {
            throw new ServiceException("会话ID不合法");
        }
        boolean changed = conversationMapper.setNotifyMutedForUser(conversationId, userId, muted) > 0;
        ImConversationVO view = conversationMapper.selectConversationForUser(userId, conversationId);
        if (view == null)
        {
            throw new ServiceException("会话不存在或无权访问");
        }
        view.setOnline(resolvePeerOnline(view, null));
        if (changed)
        {
            eventPublisher.publishEvent(new ImConversationNotifyChangedEvent(userId,
                    new ImConversationNotifyVO(conversationId, null, muted)));
        }
        return view;
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImConversation getOrCreateEntity(Long currentUserId, Long targetUserId)
    {
        validateParticipants(currentUserId, targetUserId);
        long userAId = Math.min(currentUserId, targetUserId);
        long userBId = Math.max(currentUserId, targetUserId);

        ImConversation conversation = new ImConversation();
        conversation.setUserAId(userAId);
        conversation.setUserBId(userBId);
        conversationMapper.insertOrGetId(conversation);
        if (conversation.getId() == null)
        {
            conversation.setId(conversationMapper.selectIdByUsers(userAId, userBId));
        }
        if (conversation.getId() == null)
        {
            throw new ServiceException("创建会话失败，请稍后重试");
        }
        return conversation;
    }

    public List<ImConversationVO> list(Long currentUserId)
    {
        if (globalBotService != null)
        {
            globalBotService.ensureDefaultConversation(currentUserId);
        }
        List<ImConversationVO> list = conversationMapper.selectConversationList(currentUserId);
        Set<Long> onlineIds = onlineService.onlineUserIds(list.stream().map(ImConversationVO::getPeerUserId).toList());
        Set<Long> awayIds = onlineService.awayUserIds(list.stream().map(ImConversationVO::getPeerUserId).toList(), onlineIds);
        list.forEach(item -> {
            item.setOnline(resolvePeerOnline(item, onlineIds));
            item.setAway(!item.isPeerBot() && awayIds.contains(item.getPeerUserId()));
        });
        list.sort(Comparator.comparing(ImConversationVO::getPinnedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ImConversationVO::getLastMessageTime, Comparator.nullsLast(Comparator.reverseOrder())));
        return list;
    }

    /** 查询两人之间的会话ID（只读，不创建）：AI 读取聊天记录等场景用，无会话返回 null。 */
    public Long findConversationId(Long currentUserId, Long peerUserId)
    {
        if (currentUserId == null || peerUserId == null || currentUserId <= 0 || peerUserId <= 0
                || currentUserId.equals(peerUserId))
        {
            throw new ServiceException("会话用户ID不合法");
        }
        return conversationMapper.selectIdByUsers(Math.min(currentUserId, peerUserId), Math.max(currentUserId, peerUserId));
    }

    public ImConversation getOwned(Long conversationId, Long userId)
    {
        if (conversationId == null || conversationId <= 0)
        {
            throw new ServiceException("会话ID不合法");
        }
        ImConversation conversation = conversationMapper.selectOne(new LambdaQueryWrapper<ImConversation>()
                .eq(ImConversation::getId, conversationId)
                .eq(ImConversation::getStatus, "0")
                .eq(ImConversation::getDelFlag, "0")
                .and(wrapper -> wrapper.eq(ImConversation::getUserAId, userId)
                        .or().eq(ImConversation::getUserBId, userId)));
        if (conversation == null)
        {
            throw new ServiceException("会话不存在或无权访问");
        }
        return conversation;
    }

    public ImUnreadVO unreadSummary(Long userId)
    {
        int total = 0;
        Map<Long, Integer> conversations = new LinkedHashMap<>();
        for (ImUnreadCount count : conversationMapper.selectUnreadCounts(userId))
        {
            total += count.getUnreadCount();
            if (count.isVisible())
            {
                conversations.put(count.getId(), count.getUnreadCount());
            }
        }
        // 群聊未读独立成 map（群 id 与单聊会话 id 两套自增序列，防键碰撞），total 合并两段
        Map<Long, Integer> groups = new LinkedHashMap<>();
        for (ImUnreadCount count : groupService.unreadCounts(userId))
        {
            total += count.getUnreadCount();
            groups.put(count.getId(), count.getUnreadCount());
        }
        return new ImUnreadVO(total, conversations, groups);
    }

    /**
     * 需要在设备上提醒的未读：去掉免打扰的单聊，免打扰的群只计未读的 @我。
     * 会话列表和角标仍使用 {@link #unreadSummary}。
     */
    public ImUnreadVO deviceUnread(Long userId)
    {
        int total = 0;
        Map<Long, Integer> conversations = new LinkedHashMap<>();
        for (ImUnreadCount count : conversationMapper.selectUnreadCounts(userId))
        {
            if (count.isVisible() && !count.isNotifyMuted())
            {
                total += count.getUnreadCount();
                conversations.put(count.getId(), count.getUnreadCount());
            }
        }
        Map<Long, Integer> groups = new LinkedHashMap<>();
        for (ImUnreadCount count : groupService.unreadCounts(userId))
        {
            int unread = count.getUnreadCount();
            if (count.isNotifyMuted())
            {
                unread = unread > 0 && count.isMentionUnread()
                        ? groupMessageMapper.countUnreadMentions(count.getId(), userId) : 0;
            }
            if (unread > 0)
            {
                total += unread;
                groups.put(count.getId(), unread);
            }
        }
        return new ImUnreadVO(total, conversations, groups);
    }

    /** 免打扰的群里最近一条未读 @我 的消息；未开启免打扰或没有 @我 时返回 null。 */
    public Long mutedGroupMention(Long userId, Long groupId)
    {
        return groupMessageMapper.selectMutedGroupMention(groupId, userId);
    }

    public Map<String, ImNotificationPreview> notificationPreviews(Long userId, Map<String, Integer> counts)
    {
        Map<String, ImNotificationPreview> results = new java.util.TreeMap<>();
        if (counts.keySet().stream().anyMatch(key -> !key.startsWith("g")))
            for (var chat : conversationMapper.selectNotificationPreviews(userId)) {
                String key = chat.getConversationId().toString();
                if (counts.containsKey(key))
                    ImNotificationPreview.add(results, key, chat.getPeerRemark(), null,
                            chat.getLastMessageType(), chat.getLastMessageContent());
            }
        if (counts.keySet().stream().anyMatch(key -> key.startsWith("g")))
            for (var chat : groupService.notificationPreviews(userId)) {
                String key = "g" + chat.getGroupId();
                // 免打扰的群因 @我 提醒时，最后一条不一定是那条 @我，不带预览以免误导。
                if (counts.containsKey(key) && !chat.isNotifyMuted())
                    ImNotificationPreview.add(results, key, chat.getLastSenderNickName(), chat.getGroupName(),
                            chat.getLastMessageType(), chat.getLastMessageContent());
            }
        return results;
    }

    private void validateParticipants(Long currentUserId, Long targetUserId)
    {
        if (currentUserId == null)
        {
            throw new ServiceException("登录状态无效");
        }
        if (targetUserId == null || targetUserId <= 0)
        {
            throw new ServiceException("目标用户ID不合法");
        }
        if (currentUserId.equals(targetUserId))
        {
            throw new ServiceException("不能与自己创建会话");
        }
        userService.getAvailableUser(currentUserId);
        userService.getAvailableUser(targetUserId);
    }
}
