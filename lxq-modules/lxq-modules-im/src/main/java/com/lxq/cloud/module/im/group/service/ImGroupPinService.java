package com.lxq.cloud.module.im.group.service;

import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.entity.ImGroupPinnedMessage;
import com.lxq.cloud.module.im.group.event.ImGroupActionEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupPinnedMessageMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;
import com.lxq.cloud.module.im.group.vo.ImGroupPinnedMessageVO;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 群公共置顶，与个人会话置顶互不影响。 */
@Service
@RequiredArgsConstructor
public class ImGroupPinService
{
    private static final int MAX_PINS = 10;

    private final ImGroupService groupService;
    private final ImGroupMapper groupMapper;
    private final ImGroupMessageMapper messageMapper;
    private final ImGroupPinnedMessageMapper pinMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public List<ImGroupPinnedMessageVO> pins(Long userId, Long groupId)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        List<ImGroupPinnedMessageVO> pins = pinMapper.selectVisiblePins(groupId, userId, member.getJoinMessageId());
        Map<Long, Person> people = new HashMap<>();
        pins.forEach(pin -> populateView(pin, people));
        return pins;
    }

    /** 机器人确认执行时持有群锁，再校验目标仍是全员可见的已确认消息。 */
    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void changeSharedPin(long userId, long groupId, long messageId, boolean pinned)
    {
        groupMapper.lockGroup(groupId);
        var member = requireManager(groupId,userId);
        var room = groupService.requireLocalGroupManagement(groupId);
        var target = messageMapper.selectVisibleMessage(groupId,messageId,userId,member.getJoinMessageId());
        if (room == null || !room.isOwner() || room.archived() || target == null
                || messageId <= messageMapper.sharedHistoryFloor(groupId)
                || target.getMsgType() == ImMessageContentValidator.REVOKED_MESSAGE_TYPE
                || !messageMapper.isConfirmedShared(groupId,messageId))
            throw new ServiceException("仅可操作当前全员可见的已同步消息");
        if (pinned) pin(userId,groupId,messageId);
        else unpin(userId,groupId,messageId);
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public ImGroupPinnedMessageVO pin(Long userId, Long groupId, Long messageId)
    {
        groupMapper.lockGroup(groupId);
        ImGroupMember member = requireManager(groupId, userId);
        var room = groupService.requireLocalGroupManagement(groupId);
        requireMessageId(messageId);
        ImGroupMessage message = messageMapper.selectVisibleMessage(groupId, messageId, userId, member.getJoinMessageId());
        if (message == null)
        {
            throw new ServiceException("消息不存在或无权访问");
        }
        if (message.getMsgType() == ImMessageContentValidator.REVOKED_MESSAGE_TYPE)
        {
            throw new ServiceException("不能置顶已撤回的消息");
        }

        ImGroupPinnedMessage existing = pinMapper.selectPin(groupId, messageId);
        if (existing != null)
        {
            return toView(existing, message);
        }
        if (pinMapper.countPins(groupId) >= MAX_PINS)
        {
            throw new ServiceException("群置顶最多 10 条，请先取消一条置顶");
        }

        ImGroupPinnedMessage pin = new ImGroupPinnedMessage();
        pin.setGroupId(groupId);
        pin.setMessageId(messageId);
        pin.setPinnedBy(userId);
        pin.setCreateTime(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
        try
        {
            pinMapper.insert(pin);
        }
        catch (DuplicateKeyException exception)
        {
            ImGroupPinnedMessage winner = pinMapper.selectCurrentPin(groupId, messageId);
            if (winner == null)
            {
                throw exception;
            }
            return toView(winner, message);
        }

        groupService.syncPin(room,userId,messageId,true);
        ImGroupPinnedMessageVO view = toView(pin, message);
        ImGroupEventVO payload = pinEvent(ImGroupEventVO.ACTION_PIN_ADDED, groupId, userId, messageId,
                view.getPinnedByName(), view.getPinnedAt());
        payload.setPinnedMessage(view);
        List<Long> targets = messageMapper.selectVisibleMemberIds(groupId, messageId).stream()
                .filter(id -> !ImFederationStore.isShadowId(id))
                .toList();
        eventPublisher.publishEvent(new ImGroupActionEvent(payload, List.copyOf(targets)));
        return view;
    }

    @Transactional(value = "imTransactionManager", rollbackFor = Exception.class)
    public void unpin(Long userId, Long groupId, Long messageId)
    {
        groupMapper.lockGroup(groupId);
        requireManager(groupId, userId);
        var room = groupService.requireLocalGroupManagement(groupId);
        requireMessageId(messageId);
        if (pinMapper.deletePin(groupId, messageId) > 0)
        {
            groupService.syncPin(room,userId,messageId,false);
            ImGroupEventVO payload = pinEvent(ImGroupEventVO.ACTION_PIN_REMOVED, groupId, userId, messageId,
                    groupService.resolveNickName(userId), LocalDateTime.now());
            eventPublisher.publishEvent(new ImGroupActionEvent(payload, groupService.activeMemberIds(groupId)));
        }
    }

    /** 提交后重取授权快照；退群、个人隐藏、撤回和取消置顶可能先于事件投递取得群锁。 */
    @Transactional(value = "imTransactionManager", propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public ImGroupActionEvent snapshotPinAddedDelivery(ImGroupActionEvent event)
    {
        ImGroupEventVO original = event.payload();
        Long groupId = original.getGroupId();
        Long messageId = original.getMessageId();
        groupMapper.lockGroup(groupId);
        Set<Long> originalTargets = Set.copyOf(event.targetUserIds());
        List<Long> targets = messageMapper.selectVisibleMemberIds(groupId, messageId).stream()
                .filter(originalTargets::contains)
                .toList();
        if (targets.isEmpty())
        {
            return null;
        }
        ImGroupPinnedMessageVO current = pinMapper.selectPinForDelivery(groupId, messageId);
        if (current == null || !Objects.equals(current.getId(), original.getPinnedMessage().getId()))
        {
            return null;
        }
        populateView(current, new HashMap<>());
        ImGroupEventVO payload = pinEvent(original.getAction(), groupId, original.getActorUserId(), messageId,
                original.getActorNickName(), original.getTime());
        payload.setPinnedMessage(current);
        return new ImGroupActionEvent(payload, targets);
    }

    private ImGroupMember requireManager(Long groupId, Long userId)
    {
        ImGroupMember member = groupService.requireActiveMember(groupId, userId);
        if (!ImGroupService.canManageGroup(member))
        {
            throw new ServiceException("仅群主和管理员可以管理群置顶");
        }
        return member;
    }

    private static void requireMessageId(Long messageId)
    {
        if (messageId == null || messageId <= 0)
        {
            throw new ServiceException("消息ID不合法");
        }
    }

    private ImGroupPinnedMessageVO toView(ImGroupPinnedMessage pin, ImGroupMessage message)
    {
        ImGroupPinnedMessageVO view = new ImGroupPinnedMessageVO();
        view.setId(pin.getId());
        view.setGroupId(pin.getGroupId());
        view.setMessageId(pin.getMessageId());
        view.setPinnedBy(pin.getPinnedBy());
        view.setPinnedAt(pin.getCreateTime());
        view.setSenderId(message.getSenderId());
        view.setSendTime(message.getSendTime());
        view.setMsgType(message.getMsgType());
        view.setContent(message.getContent());
        view.setMentionJson(message.getMentionJson());
        populateView(view, new HashMap<>());
        return view;
    }

    private void populateView(ImGroupPinnedMessageVO view, Map<Long, Person> people)
    {
        if (view.getMsgType() == ImMessageContentValidator.REVOKED_MESSAGE_TYPE)
        {
            view.setRevoked(true);
            view.setContent("");
        }
        view.setMentionList(view.isRevoked() ? List.of() : ImMentionCodec.parse(view.getMentionJson()));
        view.setMentionJson(null);
        Person sender = people.computeIfAbsent(view.getSenderId(), this::resolvePerson);
        view.setSenderNickName(sender.name());
        view.setSenderAvatar(sender.avatar());
        Person pinner = people.computeIfAbsent(view.getPinnedBy(), this::resolvePerson);
        view.setPinnedByName(pinner.name());
        view.setPinnedByAvatar(pinner.avatar());
    }

    private Person resolvePerson(Long userId)
    {
        if (ImFederationStore.isShadowId(userId))
        {
            return new Person(groupService.resolveNickName(userId), null);
        }
        ImUserVO user = groupService.findAvailableUser(userId);
        return new Person(ImGroupService.nickNameOf(userId, user), user == null ? null : user.getAvatar());
    }

    private record Person(String name, String avatar) {}

    private static ImGroupEventVO pinEvent(String action, Long groupId, Long userId, Long messageId,
                                           String actorNickName, LocalDateTime time)
    {
        ImGroupEventVO event = new ImGroupEventVO();
        event.setGroupId(groupId);
        event.setAction(action);
        event.setActorUserId(userId);
        event.setActorNickName(actorNickName);
        event.setMessageId(messageId);
        event.setTime(time);
        return event;
    }
}
