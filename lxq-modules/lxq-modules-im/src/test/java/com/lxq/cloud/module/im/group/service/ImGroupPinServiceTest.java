package com.lxq.cloud.module.im.group.service;

import com.lxq.cloud.module.im.federation.ImFederationStore;

import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.entity.ImGroupPinnedMessage;
import com.lxq.cloud.module.im.group.event.ImGroupActionEvent;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMemberMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupPinnedMessageMapper;
import com.lxq.cloud.module.im.group.vo.ImGroupEventVO;
import com.lxq.cloud.module.im.group.vo.ImGroupPinnedMessageVO;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.service.ImMessageContentValidator;
import com.lxq.cloud.module.im.service.ImOnlineService;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ImGroupPinServiceTest
{
    private static final long GROUP_ID = 10;
    private static final long MESSAGE_ID = 101;
    private static final long PIN_ID = 7;
    private static final long OWNER_ID = 1;
    private static final long ADMIN_ID = 2;
    private static final long SENDER_ID = 3;
    private static final long READER_ID = 4;
    private static final long HIDDEN_RECIPIENT_ID = 5;
    private static final long NEW_MEMBER_ID = 6;
    private static final LocalDateTime PINNED_AT = LocalDateTime.of(2026, 1, 2, 0, 0);

    @Mock private ImGroupMapper groupMapper;
    @Mock private ImGroupMemberMapper memberMapper;
    @Mock private ImGroupMessageMapper messageMapper;
    @Mock private ImGroupPinnedMessageMapper pinMapper;
    @Mock private ImUserMapper userMapper;
    @Mock private ImOnlineService onlineService;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private ImFederationStore federation;
    @Mock private ImFederationControlClient federationControl;
    @Mock private ImMessageContentValidator contentValidator;

    private ImGroupPinService service;

    @BeforeEach
    void setUp()
    {
        ImGroupService groupService = new ImGroupService(groupMapper, memberMapper, userMapper,
                onlineService, eventPublisher, federation, federationControl, contentValidator);
        service = new ImGroupPinService(groupService, groupMapper, messageMapper, pinMapper, eventPublisher);
    }

    @Test
    void ordinaryMemberCannotPinOrUnpin()
    {
        activeGroup();
        member(READER_ID, ImGroupMember.ROLE_MEMBER, 0);

        assertThatThrownBy(() -> service.pin(READER_ID, GROUP_ID, MESSAGE_ID))
                .isInstanceOf(ServiceException.class).hasMessageContaining("仅群主和管理员");
        assertThatThrownBy(() -> service.unpin(READER_ID, GROUP_ID, MESSAGE_ID))
                .isInstanceOf(ServiceException.class).hasMessageContaining("仅群主和管理员");
        verify(pinMapper, never()).insert(any(ImGroupPinnedMessage.class));
        verify(pinMapper, never()).deletePin(GROUP_ID, MESSAGE_ID);
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void ownerCanPinAndAdminCanUnpinWithoutBroadcastingABodyOrDuplicatingRemoval()
    {
        activeGroup();
        member(OWNER_ID, ImGroupMember.ROLE_OWNER, 0);
        member(ADMIN_ID, ImGroupMember.ROLE_ADMIN, 0);
        ImGroupMessage message = message(1);
        message.setSenderHidden(true);
        message.setMentionJson("[{\"userId\":42,\"nickName\":\"群称呼\"}]");
        when(messageMapper.selectVisibleMessage(GROUP_ID, MESSAGE_ID, OWNER_ID, 0)).thenReturn(message);
        when(messageMapper.selectVisibleMemberIds(GROUP_ID, MESSAGE_ID))
                .thenReturn(List.of(OWNER_ID, ADMIN_ID, READER_ID));
        user(SENDER_ID, "林清", "/statics/sender.png");
        user(OWNER_ID, "群主", "/statics/pinner.png");
        when(pinMapper.insert(any(ImGroupPinnedMessage.class))).thenAnswer(invocation -> {
            invocation.<ImGroupPinnedMessage>getArgument(0).setId(PIN_ID);
            return 1;
        });
        when(pinMapper.deletePin(GROUP_ID, MESSAGE_ID)).thenReturn(1, 0);
        when(memberMapper.selectActiveMemberIds(GROUP_ID)).thenReturn(
                List.of(OWNER_ID, ADMIN_ID, SENDER_ID, READER_ID, HIDDEN_RECIPIENT_ID, NEW_MEMBER_ID));

        ImGroupPinnedMessageVO pinned = service.pin(OWNER_ID, GROUP_ID, MESSAGE_ID);
        service.unpin(ADMIN_ID, GROUP_ID, MESSAGE_ID);
        service.unpin(ADMIN_ID, GROUP_ID, MESSAGE_ID);

        assertThat(pinned.getContent()).isEqualTo("消息原文");
        assertThat(pinned.getMentionList()).singleElement().satisfies(m -> assertThat(m.getUserId()).isEqualTo(42L));
        assertThat(pinned.getMentionJson()).isNull();
        assertThat(pinned.getSenderNickName()).isEqualTo("林清");
        assertThat(pinned.getSenderAvatar()).isEqualTo("/statics/sender.png");
        assertThat(pinned.getPinnedByName()).isEqualTo("群主");
        assertThat(pinned.getPinnedByAvatar()).isEqualTo("/statics/pinner.png");
        ArgumentCaptor<ImGroupActionEvent> captor = ArgumentCaptor.forClass(ImGroupActionEvent.class);
        verify(eventPublisher, times(2)).publishEvent(captor.capture());
        ImGroupActionEvent added = captor.getAllValues().get(0);
        assertThat(added.payload().getAction()).isEqualTo("pin_added");
        assertThat(added.payload().getPinnedMessage()).isEqualTo(pinned);
        assertThat(added.targetUserIds()).containsExactly(OWNER_ID, ADMIN_ID, READER_ID);
        ImGroupActionEvent removed = captor.getAllValues().get(1);
        assertThat(removed.payload().getAction()).isEqualTo("pin_removed");
        assertThat(removed.payload().getMessageId()).isEqualTo(MESSAGE_ID);
        assertThat(removed.payload().getActorUserId()).isEqualTo(ADMIN_ID);
        assertThat(removed.payload().getPinnedMessage()).isNull();
    }

    @Test
    void duplicatePinReturnsOriginalEvenAtCapacityButAnEleventhPinIsRejected()
    {
        activeGroup();
        member(ADMIN_ID, ImGroupMember.ROLE_ADMIN, 0);
        when(messageMapper.selectVisibleMessage(GROUP_ID, MESSAGE_ID, ADMIN_ID, 0)).thenReturn(message(1));
        when(messageMapper.selectVisibleMessage(GROUP_ID, 102L, ADMIN_ID, 0)).thenReturn(message(1));
        when(pinMapper.selectPin(GROUP_ID, MESSAGE_ID)).thenReturn(pinRow());
        when(pinMapper.countPins(GROUP_ID)).thenReturn(10);

        ImGroupPinnedMessageVO replay = service.pin(ADMIN_ID, GROUP_ID, MESSAGE_ID);

        assertThat(replay.getId()).isEqualTo(PIN_ID);
        assertThat(replay.getPinnedBy()).isEqualTo(OWNER_ID);
        assertThat(replay.getPinnedAt()).isEqualTo(PINNED_AT);
        assertThatThrownBy(() -> service.pin(ADMIN_ID, GROUP_ID, 102L))
                .isInstanceOf(ServiceException.class).hasMessage("群置顶最多 10 条，请先取消一条置顶");
        verify(pinMapper, never()).insert(any(ImGroupPinnedMessage.class));
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void recoversFromUniqueKeyRaceWithoutPublishingDuplicatePin()
    {
        activeGroup();
        member(ADMIN_ID, ImGroupMember.ROLE_ADMIN, 0);
        when(messageMapper.selectVisibleMessage(GROUP_ID, MESSAGE_ID, ADMIN_ID, 0)).thenReturn(message(1));
        when(pinMapper.insert(any(ImGroupPinnedMessage.class))).thenThrow(new DuplicateKeyException("duplicate"));
        when(pinMapper.selectCurrentPin(GROUP_ID, MESSAGE_ID)).thenReturn(pinRow());

        ImGroupPinnedMessageVO replay = service.pin(ADMIN_ID, GROUP_ID, MESSAGE_ID);

        assertThat(replay.getId()).isEqualTo(PIN_ID);
        assertThat(replay.getPinnedBy()).isEqualTo(OWNER_ID);
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void cannotPinPersonalHiddenMessageOrMessageAtJoinWatermark()
    {
        activeGroup();
        member(ADMIN_ID, ImGroupMember.ROLE_ADMIN, 0);
        member(NEW_MEMBER_ID, ImGroupMember.ROLE_ADMIN, MESSAGE_ID);
        when(messageMapper.selectVisibleMessage(GROUP_ID, MESSAGE_ID, ADMIN_ID, 0)).thenReturn(null);
        when(messageMapper.selectVisibleMessage(GROUP_ID, MESSAGE_ID, NEW_MEMBER_ID, MESSAGE_ID)).thenReturn(null);
        when(pinMapper.selectVisiblePins(GROUP_ID, NEW_MEMBER_ID, MESSAGE_ID)).thenReturn(List.of());

        assertThatThrownBy(() -> service.pin(ADMIN_ID, GROUP_ID, MESSAGE_ID))
                .isInstanceOf(ServiceException.class).hasMessageContaining("无权访问");
        assertThatThrownBy(() -> service.pin(NEW_MEMBER_ID, GROUP_ID, MESSAGE_ID))
                .isInstanceOf(ServiceException.class).hasMessageContaining("无权访问");
        assertThat(service.pins(NEW_MEMBER_ID, GROUP_ID)).isEmpty();
        verify(pinMapper, never()).insert(any(ImGroupPinnedMessage.class));
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void listUsesSeparateProfilesForSenderAndPinnerEvenWhenNickNameIsBlank()
    {
        activeGroup();
        member(READER_ID, ImGroupMember.ROLE_MEMBER, 0);
        when(pinMapper.selectVisiblePins(GROUP_ID, READER_ID, 0)).thenReturn(List.of(pinView(1)));
        user(SENDER_ID, "林清", "/statics/sender.png");
        user(OWNER_ID, " ", "/statics/pinner.png");

        ImGroupPinnedMessageVO pin = service.pins(READER_ID, GROUP_ID).get(0);

        assertThat(pin.getSenderNickName()).isEqualTo("林清");
        assertThat(pin.getSenderAvatar()).isEqualTo("/statics/sender.png");
        assertThat(pin.getPinnedByName()).isEqualTo("用户1");
        assertThat(pin.getPinnedByAvatar()).isEqualTo("/statics/pinner.png");
    }

    @Test
    void cannotPinAlreadyRevokedMessageButExistingRevokedPinStaysRedacted()
    {
        activeGroup();
        member(OWNER_ID, ImGroupMember.ROLE_OWNER, 0);
        when(messageMapper.selectVisibleMessage(GROUP_ID, MESSAGE_ID, OWNER_ID, 0)).thenReturn(message(4));
        when(pinMapper.selectVisiblePins(GROUP_ID, OWNER_ID, 0)).thenReturn(List.of(pinView(4)));

        assertThatThrownBy(() -> service.pin(OWNER_ID, GROUP_ID, MESSAGE_ID))
                .isInstanceOf(ServiceException.class).hasMessageContaining("不能置顶已撤回的消息");
        ImGroupPinnedMessageVO item = service.pins(OWNER_ID, GROUP_ID).get(0);
        assertThat(item.isRevoked()).isTrue();
        assertThat(item.getContent()).isEmpty();
        assertThat(item.getMessageId()).isEqualTo(MESSAGE_ID);
        assertThat(item.getSenderNickName()).isEqualTo("用户3");
        assertThat(item.getSenderAvatar()).isNull();
    }

    @Test
    void delayedPinDeliveryNeverUsesTheOldBodyOrAddsRecipientsOutsideOriginalSnapshot()
    {
        ImGroupEventVO original = new ImGroupEventVO();
        original.setAction(ImGroupEventVO.ACTION_PIN_ADDED);
        original.setGroupId(GROUP_ID);
        original.setMessageId(MESSAGE_ID);
        original.setActorUserId(OWNER_ID);
        original.setPinnedMessage(pinView(1));
        ImGroupActionEvent queued = new ImGroupActionEvent(original, List.of(OWNER_ID, ADMIN_ID, READER_ID));
        // 管理员已个人隐藏；不在最初目标的用户也不能由延迟投递补发。
        when(messageMapper.selectVisibleMemberIds(GROUP_ID, MESSAGE_ID))
                .thenReturn(List.of(OWNER_ID, READER_ID, HIDDEN_RECIPIENT_ID));
        when(pinMapper.selectPinForDelivery(GROUP_ID, MESSAGE_ID)).thenReturn(pinView(4));
        user(SENDER_ID, "林清", "/statics/sender.png");
        user(OWNER_ID, "群主", "/statics/pinner.png");

        ImGroupActionEvent delivery = service.snapshotPinAddedDelivery(queued);

        assertThat(delivery.targetUserIds()).containsExactly(OWNER_ID, READER_ID);
        assertThat(delivery.payload().getPinnedMessage().isRevoked()).isTrue();
        assertThat(delivery.payload().getPinnedMessage().getContent()).isEmpty();
        assertThat(delivery.payload().getPinnedMessage().getSenderAvatar()).isEqualTo("/statics/sender.png");
        assertThat(delivery.payload().getPinnedMessage().getPinnedByAvatar()).isEqualTo("/statics/pinner.png");
    }

    private void activeGroup()
    {
        ImGroup group = new ImGroup();
        group.setId(GROUP_ID);
        group.setStatus(ImGroup.STATUS_NORMAL);
        group.setDelFlag("0");
        when(groupMapper.selectById(GROUP_ID)).thenReturn(group);
    }

    private void member(long userId, int role, long joinMessageId)
    {
        ImGroupMember member = new ImGroupMember();
        member.setRole(role);
        member.setStatus(ImGroupMember.STATUS_ACTIVE);
        member.setJoinMessageId(joinMessageId);
        when(memberMapper.selectMember(GROUP_ID, userId)).thenReturn(member);
    }

    private void user(long id, String nickName, String avatar)
    {
        ImUserVO profile = new ImUserVO();
        profile.setNickName(nickName);
        profile.setAvatar(avatar);
        when(userMapper.selectAvailableUserById(id)).thenReturn(profile);
    }

    private ImGroupMessage message(int type)
    {
        ImGroupMessage message = new ImGroupMessage();
        message.setGroupId(GROUP_ID);
        message.setSenderId(SENDER_ID);
        message.setMsgType(type);
        message.setContent("消息原文");
        return message;
    }

    private ImGroupPinnedMessage pinRow()
    {
        ImGroupPinnedMessage pin = new ImGroupPinnedMessage();
        pin.setId(PIN_ID);
        pin.setGroupId(GROUP_ID);
        pin.setMessageId(MESSAGE_ID);
        pin.setPinnedBy(OWNER_ID);
        pin.setCreateTime(PINNED_AT);
        return pin;
    }

    private ImGroupPinnedMessageVO pinView(int type)
    {
        ImGroupPinnedMessageVO pin = new ImGroupPinnedMessageVO();
        pin.setId(PIN_ID);
        pin.setGroupId(GROUP_ID);
        pin.setMessageId(MESSAGE_ID);
        pin.setSenderId(SENDER_ID);
        pin.setPinnedBy(OWNER_ID);
        pin.setPinnedAt(PINNED_AT);
        pin.setMsgType(type);
        pin.setContent("消息原文");
        return pin;
    }
}
