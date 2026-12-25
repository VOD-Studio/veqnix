package com.lxq.cloud.module.im.service;

import com.lxq.cloud.module.im.entity.ImMessage;
import com.lxq.cloud.module.im.entity.ImMessageReaction;
import com.lxq.cloud.module.im.event.ImMessageUpdatedEvent;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ImMessageReactionServiceTest
{
    private static final long ALICE = 1L;
    private static final long BOB = 2L;
    private static final long OUTSIDER = 3L;
    private static final long CONVERSATION = 11L;
    private static final long GROUP = 22L;
    private static final long MESSAGE = 44L;
    private static final long JOINED_AT = 40L;
    private static final int DIRECT = ImMessageReaction.SOURCE_DIRECT;
    private static final int IN_GROUP = ImMessageReaction.SOURCE_GROUP;

    @Mock
    private ImMessageReactionMapper reactions;
    @Mock
    private ImMessageMapper messages;
    @Mock
    private ImConversationService conversations;
    @Mock
    private ImGroupMapper groupMapper;
    @Mock
    private ImGroupMessageMapper groupMessages;
    @Mock
    private ImGroupService groups;
    @Mock
    private ImGroupMessageService groupMessageService;
    @Mock
    private ImFederationStore federation;
    @Mock
    private ApplicationEventPublisher events;
    @InjectMocks
    private ImMessageReactionService service;

    // ============ 单聊 ============

    @Test
    void receiverReactsAndBothSidesAreUpdated()
    {
        when(messages.selectByIdForUpdate(MESSAGE)).thenReturn(direct(1));
        when(reactions.add(DIRECT, MESSAGE, BOB, "👍")).thenReturn(1);
        when(reactions.selectByMessages(DIRECT, List.of(MESSAGE))).thenReturn(List.of(row(MESSAGE, BOB, "👍")));

        ImMessageVO view = service.reactDirect(BOB, MESSAGE, " 👍 ", true);

        assertThat(view.getReactions()).containsExactly(new ImGroupMessageVO.Reaction("👍", List.of("2"), null));
        verify(conversations).getOwned(CONVERSATION, BOB);
        ArgumentCaptor<ImMessageUpdatedEvent> event = ArgumentCaptor.forClass(ImMessageUpdatedEvent.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue().targetUserIds()).containsExactly(ALICE, BOB);
        assertThat(event.getValue().message()).isSameAs(view);
    }

    @Test
    void repeatedReactionIsNotPushedAgain()
    {
        when(messages.selectByIdForUpdate(MESSAGE)).thenReturn(direct(1));
        when(reactions.add(DIRECT, MESSAGE, BOB, "👍")).thenReturn(0);
        when(reactions.selectByMessages(DIRECT, List.of(MESSAGE))).thenReturn(List.of(row(MESSAGE, BOB, "👍")));

        assertThat(service.reactDirect(BOB, MESSAGE, "👍", true).getReactions()).hasSize(1);

        verify(events, never()).publishEvent(any());
    }

    @Test
    void cancellingLastReactionReturnsAnEmptyListForClientsToClear()
    {
        when(messages.selectByIdForUpdate(MESSAGE)).thenReturn(direct(1));
        when(reactions.remove(DIRECT, MESSAGE, ALICE, "🎉")).thenReturn(1);
        when(reactions.selectByMessages(DIRECT, List.of(MESSAGE))).thenReturn(List.of());

        assertThat(service.reactDirect(ALICE, MESSAGE, "🎉", false).getReactions()).isNotNull().isEmpty();

        verify(events).publishEvent(any(ImMessageUpdatedEvent.class));
    }

    @Test
    void messageDeletedByPeerIsNotPushedBackToThem()
    {
        ImMessage message = direct(1);
        message.setReceiverHidden(true);
        when(messages.selectByIdForUpdate(MESSAGE)).thenReturn(message);
        when(reactions.add(DIRECT, MESSAGE, ALICE, "👍")).thenReturn(1);

        service.reactDirect(ALICE, MESSAGE, "👍", true);

        ArgumentCaptor<ImMessageUpdatedEvent> event = ArgumentCaptor.forClass(ImMessageUpdatedEvent.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue().targetUserIds()).containsExactly(ALICE);
    }

    @Test
    void outsiderAndOwnerOfDeletedCopyCannotReact()
    {
        ImMessage message = direct(1);
        message.setReceiverHidden(true);
        when(messages.selectByIdForUpdate(MESSAGE)).thenReturn(message);

        assertThatThrownBy(() -> service.reactDirect(OUTSIDER, MESSAGE, "👍", true))
                .isInstanceOf(ServiceException.class).hasMessageContaining("无权访问");
        assertThatThrownBy(() -> service.reactDirect(BOB, MESSAGE, "👍", true))
                .isInstanceOf(ServiceException.class).hasMessageContaining("无权访问");
        verifyNoInteractions(reactions, events);
    }

    @Test
    void revokedAndSystemMessagesCannotBeReactedTo()
    {
        when(messages.selectByIdForUpdate(MESSAGE)).thenReturn(
                direct(ImMessageContentValidator.REVOKED_MESSAGE_TYPE), direct(ImMessageContentValidator.PAT_MESSAGE_TYPE));

        assertThatThrownBy(() -> service.reactDirect(BOB, MESSAGE, "👍", true)).hasMessageContaining("已撤回");
        assertThatThrownBy(() -> service.reactDirect(BOB, MESSAGE, "👍", true)).hasMessageContaining("不支持回应");
        verifyNoInteractions(reactions, events);
    }

    @Test
    void invalidEmojiIsRejectedBeforeLocking()
    {
        for (String emoji : new String[] { null, "  ", "a\nb", "😀".repeat(65) })
        {
            assertThatThrownBy(() -> service.reactDirect(BOB, MESSAGE, emoji, true))
                    .isInstanceOf(ServiceException.class).hasMessageContaining("回应无效");
        }
        verifyNoInteractions(messages, reactions);
    }

    @Test
    void twentyFirstEmojiOnOneMessageIsRejected()
    {
        when(messages.selectByIdForUpdate(MESSAGE)).thenReturn(direct(1));
        when(reactions.add(DIRECT, MESSAGE, BOB, "🧩")).thenReturn(1);
        when(reactions.countByUser(DIRECT, MESSAGE, BOB)).thenReturn(21);

        assertThatThrownBy(() -> service.reactDirect(BOB, MESSAGE, "🧩", true)).hasMessageContaining("20种");
        verify(events, never()).publishEvent(any());
    }

    // ============ 群聊 ============

    @Test
    void groupReactionIsPushedToMembersWhoCanSeeTheMessage()
    {
        ImGroupMessage message = visibleGroupMessage(1, false);
        when(groupMessageService.view(message)).thenReturn(ImGroupMessageVO.from(message));
        when(reactions.add(IN_GROUP, MESSAGE, BOB, "👍")).thenReturn(1);
        when(reactions.selectByMessages(IN_GROUP, List.of(MESSAGE)))
                .thenReturn(List.of(row(MESSAGE, ALICE, "🎉"), row(MESSAGE, BOB, "👍"), row(MESSAGE, OUTSIDER, "🎉")));
        when(groupMessages.selectVisibleMemberIds(GROUP, MESSAGE)).thenReturn(List.of(ALICE, BOB, 8000000000000001L));

        ImGroupMessageVO view = service.reactGroup(BOB, GROUP, MESSAGE, "👍", true);

        assertThat(view.getReactions()).containsExactly(
                new ImGroupMessageVO.Reaction("🎉", List.of("1", "3"), null),
                new ImGroupMessageVO.Reaction("👍", List.of("2"), null));
        verify(groupMapper).lockGroup(GROUP);
        ArgumentCaptor<ImGroupActionEvent> event = ArgumentCaptor.forClass(ImGroupActionEvent.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue().targetUserIds()).containsExactly(ALICE, BOB);
        assertThat(event.getValue().payload().getAction()).isEqualTo(ImGroupEventVO.ACTION_MESSAGE_UPDATED);
        assertThat(event.getValue().payload().getUpdatedMessage()).isSameAs(view);
    }

    @Test
    void messageBeforeJoiningIsNotReachable()
    {
        when(groups.requireActiveMember(GROUP, BOB)).thenReturn(member(false));
        when(groupMessages.selectVisibleMessage(GROUP, MESSAGE, BOB, JOINED_AT)).thenReturn(null);

        assertThatThrownBy(() -> service.reactGroup(BOB, GROUP, MESSAGE, "👍", true)).hasMessageContaining("无权访问");
        verifyNoInteractions(reactions, events);
    }

    @Test
    void mutedMemberCanOnlyCancel()
    {
        ImGroupMessage message = visibleGroupMessage(1, true);
        when(groupMessageService.view(message)).thenReturn(ImGroupMessageVO.from(message));
        when(reactions.remove(IN_GROUP, MESSAGE, BOB, "👍")).thenReturn(1);

        assertThatThrownBy(() -> service.reactGroup(BOB, GROUP, MESSAGE, "👍", true)).hasMessageContaining("禁言");
        service.reactGroup(BOB, GROUP, MESSAGE, "👍", false);

        verify(reactions, never()).add(IN_GROUP, MESSAGE, BOB, "👍");
        verify(events).publishEvent(any(ImGroupActionEvent.class));
    }

    @Test
    void federatedMessageIsHandedToFederation()
    {
        ImGroupMessage message = visibleGroupMessage(1, false);
        ImGroupMessageVO view = ImGroupMessageVO.from(message);
        view.setFederationId("44@lxq.example");
        view.setFederationStatus("confirmed");
        ImGroupMessageVO updated = new ImGroupMessageVO();
        when(groupMessageService.view(message)).thenReturn(view);
        when(federation.reactLocal(GROUP, MESSAGE, BOB, "👍", true, null, null)).thenReturn(updated);

        assertThat(service.reactGroup(BOB, GROUP, MESSAGE, "👍", true)).isSameAs(updated);
        verifyNoInteractions(reactions, events);
    }

    @Test
    void archivedMirrorRoomIsReadOnly()
    {
        ImGroupMessage message = visibleGroupMessage(1, false);
        when(groupMessageService.view(message)).thenReturn(ImGroupMessageVO.from(message));
        when(federation.findRoom(GROUP)).thenReturn(new ImFederationStore.Room(GROUP, "room@peer.example", "peer.example", "mirror", true));

        assertThatThrownBy(() -> service.reactGroup(BOB, GROUP, MESSAGE, "👍", true)).hasMessageContaining("已归档");
        verifyNoInteractions(reactions, events);
    }

    // ============ 历史 ============

    @Test
    void pageIsLoadedInOneQueryAndKeepsFederatedReactions()
    {
        ImGroupMessageVO plain = groupView(50L, 1);
        ImGroupMessageVO untouched = groupView(51L, 2);
        ImGroupMessageVO revoked = groupView(52L, ImMessageContentValidator.REVOKED_MESSAGE_TYPE);
        ImGroupMessageVO remote = groupView(53L, 1);
        remote.setFederationId("53@peer.example");
        List<ImGroupMessageVO.Reaction> remoteReactions =
                List.of(new ImGroupMessageVO.Reaction("🚀", List.of("9"), null));
        remote.setReactions(remoteReactions);
        when(reactions.selectByMessages(IN_GROUP, List.of(50L, 51L))).thenReturn(List.of(row(50L, ALICE, "👍")));

        service.attachGroup(List.of(plain, untouched, revoked, remote));

        assertThat(plain.getReactions()).containsExactly(new ImGroupMessageVO.Reaction("👍", List.of("1"), null));
        assertThat(untouched.getReactions()).isEmpty();
        assertThat(revoked.getReactions()).isNull();
        assertThat(remote.getReactions()).isSameAs(remoteReactions);
    }

    @Test
    void emptyPageDoesNotQuery()
    {
        service.attachDirect(List.of());
        service.attachGroup(List.of());
        verifyNoInteractions(reactions);
    }

    private ImGroupMessage visibleGroupMessage(int type, boolean muted)
    {
        ImGroupMessage message = new ImGroupMessage();
        message.setId(MESSAGE);
        message.setGroupId(GROUP);
        message.setSenderId(ALICE);
        message.setMsgType(type);
        message.setContent("群消息");
        when(groups.requireActiveMember(GROUP, BOB)).thenReturn(member(muted));
        when(groupMessages.selectVisibleMessage(GROUP, MESSAGE, BOB, JOINED_AT)).thenReturn(message);
        return message;
    }

    private static ImGroupMember member(boolean muted)
    {
        ImGroupMember member = new ImGroupMember();
        member.setGroupId(GROUP);
        member.setUserId(BOB);
        member.setJoinMessageId(JOINED_AT);
        member.setMuted(muted);
        return member;
    }

    private static ImMessage direct(int type)
    {
        ImMessage message = new ImMessage();
        message.setId(MESSAGE);
        message.setConversationId(CONVERSATION);
        message.setSenderId(ALICE);
        message.setReceiverId(BOB);
        message.setMsgType(type);
        message.setMsgStatus(0);
        message.setContent("单聊消息");
        message.setDelFlag("0");
        return message;
    }

    private static ImGroupMessageVO groupView(long id, int type)
    {
        ImGroupMessageVO view = new ImGroupMessageVO();
        view.setMsgId(id);
        view.setGroupId(GROUP);
        view.setMsgType(type);
        return view;
    }

    private static ImMessageReaction row(long messageId, long userId, String emoji)
    {
        ImMessageReaction row = new ImMessageReaction();
        row.setMessageId(messageId);
        row.setUserId(userId);
        row.setEmoji(emoji);
        return row;
    }
}
