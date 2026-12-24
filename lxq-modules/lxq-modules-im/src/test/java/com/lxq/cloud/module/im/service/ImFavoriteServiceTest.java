package com.lxq.cloud.module.im.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.im.dto.CreateImFavoriteRequest;
import com.lxq.cloud.module.im.entity.ImMessage;
import com.lxq.cloud.module.im.entity.ImMessageFavorite;
import com.lxq.cloud.module.im.group.entity.ImGroup;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.mapper.ImGroupMapper;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.mapper.ImMessageFavoriteMapper;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.vo.ImMessageFavoriteVO;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ImFavoriteServiceTest
{
    private static final long ALICE = 1L;
    private static final long BOB = 2L;
    private static final long OUTSIDER = 3L;
    private static final long CONVERSATION = 11L;
    private static final long GROUP = 22L;
    private static final long MESSAGE = 44L;
    private static final long FAVORITE = 91L;
    private static final LocalDateTime SEND_TIME = LocalDateTime.of(2026, 11, 1, 9, 30);

    @Mock
    private ImMessageFavoriteMapper favorites;
    @Mock
    private ImMessageMapper messages;
    @Mock
    private ImGroupService groups;
    @Mock
    private ImGroupMapper groupMapper;
    @Mock
    private ImGroupMessageMapper groupMessages;
    @Mock
    private ImUserMapper users;
    @InjectMocks
    private ImFavoriteService service;

    @Test
    void shouldKeepAuthoritativeSnapshotForEachAllowedDirectMessageType()
    {
        ImMessage message = directMessage();
        // 对方隐藏不影响本人；发送者名空白时回退登录名。
        message.setReceiverHidden(true);
        when(favorites.lockAccount(ALICE)).thenReturn(ALICE);
        when(favorites.selectVisiblePeer(ALICE, CONVERSATION)).thenReturn(BOB);
        when(messages.selectById(MESSAGE)).thenReturn(message);
        when(users.selectAvailableUserById(ALICE)).thenReturn(user("alice", " ", "/statics/a.png"));
        when(users.selectAvailableUserById(BOB)).thenReturn(user("bob", "小鲍", null));
        when(favorites.insert(any(ImMessageFavorite.class))).thenAnswer(invocation -> {
            ImMessageFavorite snapshot = invocation.getArgument(0);
            assertThat(snapshot.getUserId()).isEqualTo(ALICE);
            snapshot.setId(FAVORITE);
            return 1;
        });
        CreateImFavoriteRequest request = request(1);
        for (int type : new int[]{1, 2, 3, 5, 6, 7, 9})
        {
            message.setMsgType(type);
            ImMessageFavoriteVO view = service.add(ALICE, request);
            assertThat(view.getId()).isEqualTo(FAVORITE);
            assertThat(view.getMsgType()).isEqualTo(type);
            assertThat(view.getMessageId()).isEqualTo(MESSAGE);
            assertThat(view.getConversationId()).isEqualTo(CONVERSATION);
            assertThat(view.getPeerUserId()).isEqualTo(BOB);
            assertThat(view.getGroupId()).isNull();
            assertThat(view.getContent()).isEqualTo("原消息");
            assertThat(view.getSenderId()).isEqualTo(ALICE);
            assertThat(view.getSenderName()).isEqualTo("alice");
            assertThat(view.getSenderAvatar()).isEqualTo("/statics/a.png");
            assertThat(view.getConversationName()).isEqualTo("小鲍");
            assertThat(view.getSendTime()).isEqualTo(SEND_TIME);
        }
    }

    @Test
    void shouldRejectNonParticipantAndPersonallyHiddenConversation()
    {
        when(favorites.lockAccount(OUTSIDER)).thenReturn(OUTSIDER);
        when(favorites.lockAccount(ALICE)).thenReturn(ALICE);
        // 仅本人可见的会话投影：外人以及已隐藏该会话的成员均无结果。
        when(favorites.selectVisiblePeer(OUTSIDER, CONVERSATION)).thenReturn(null);
        when(favorites.selectVisiblePeer(ALICE, CONVERSATION)).thenReturn(null);
        assertUnavailable(OUTSIDER, request(1));
        assertUnavailable(ALICE, request(1));
        verifyNoInteractions(messages);
    }

    @Test
    void shouldRejectSenderAndReceiverPersonalMessageHides()
    {
        when(favorites.lockAccount(ALICE)).thenReturn(ALICE);
        when(favorites.lockAccount(BOB)).thenReturn(BOB);
        when(favorites.selectVisiblePeer(ALICE, CONVERSATION)).thenReturn(BOB);
        when(favorites.selectVisiblePeer(BOB, CONVERSATION)).thenReturn(ALICE);
        ImMessage message = directMessage();
        when(messages.selectById(MESSAGE)).thenReturn(message);

        message.setSenderHidden(true);
        assertUnavailable(ALICE, request(1));
        message.setSenderHidden(false);
        message.setReceiverHidden(true);
        assertUnavailable(BOB, request(1));
    }

    @Test
    void shouldRejectDeletedMisroutedAndUnsupportedDirectMessages()
    {
        when(favorites.lockAccount(ALICE)).thenReturn(ALICE);
        when(favorites.selectVisiblePeer(ALICE, CONVERSATION)).thenReturn(BOB);
        ImMessage message = directMessage();
        when(messages.selectById(MESSAGE)).thenReturn(message);
        CreateImFavoriteRequest request = request(1);

        message.setDelFlag("2");
        assertUnavailable(ALICE, request);
        message.setDelFlag("0");
        message.setConversationId(CONVERSATION + 1);
        assertUnavailable(ALICE, request);
        message.setConversationId(CONVERSATION);
        for (Integer type : new Integer[]{null, 0, 4, 8, 10})
        {
            message.setMsgType(type);
            assertUnavailable(ALICE, request);
        }
    }

    @Test
    void shouldAllowOrdinaryGroupMemberToFavoriteAndRejectRevokedOrSystemMessages()
    {
        when(favorites.lockAccount(ALICE)).thenReturn(ALICE);
        ImGroupMember member = new ImGroupMember();
        member.setRole(3);
        member.setJoinMessageId(MESSAGE - 1);
        when(groups.requireActiveMember(GROUP, ALICE)).thenReturn(member);
        ImGroupMessage message = new ImGroupMessage();
        message.setId(MESSAGE);
        message.setGroupId(GROUP);
        message.setSenderId(BOB);
        message.setContent("群内消息");
        message.setSendTime(SEND_TIME);
        when(groupMessages.selectVisibleMessage(GROUP, MESSAGE, ALICE, MESSAGE - 1)).thenReturn(message);
        ImGroup group = new ImGroup();
        group.setGroupName("项目群");
        when(groupMapper.selectById(GROUP)).thenReturn(group);
        when(users.selectAvailableUserById(BOB)).thenReturn(user("bob", "小鲍", null));
        when(favorites.insert(any(ImMessageFavorite.class))).thenAnswer(invocation -> {
            invocation.<ImMessageFavorite>getArgument(0).setId(FAVORITE);
            return 1;
        });
        for (int type : new int[]{1, 2, 3, 5, 6, 7, 9})
        {
            message.setMsgType(type);
            ImMessageFavoriteVO view = service.add(ALICE, request(2));
            assertThat(view.getMsgType()).isEqualTo(type);
            assertThat(view.getGroupId()).isEqualTo(GROUP);
            assertThat(view.getConversationId()).isNull();
            assertThat(view.getPeerUserId()).isNull();
            assertThat(view.getConversationName()).isEqualTo("项目群");
            assertThat(view.getSenderName()).isEqualTo("小鲍");
        }
        for (Integer type : new Integer[]{null, 0, 4, 8, 10})
        {
            message.setMsgType(type);
            assertThatThrownBy(() -> service.add(ALICE, request(2)))
                    .isInstanceOf(ServiceException.class).hasMessage("消息不可收藏");
        }
    }

    @Test
    void shouldRejectNonMemberAndMessagesAtJoinWatermark()
    {
        when(favorites.lockAccount(OUTSIDER)).thenReturn(OUTSIDER);
        when(favorites.lockAccount(ALICE)).thenReturn(ALICE);
        when(groups.requireActiveMember(GROUP, OUTSIDER)).thenThrow(new ServiceException("你不在该群中或群已解散"));
        ImGroupMember member = new ImGroupMember();
        member.setJoinMessageId(MESSAGE);
        when(groups.requireActiveMember(GROUP, ALICE)).thenReturn(member);
        assertThatThrownBy(() -> service.add(OUTSIDER, request(2))).hasMessage("你不在该群中或群已解散");
        assertUnavailable(ALICE, request(2));
        verifyNoInteractions(groupMessages);
    }

    @Test
    void shouldRejectMessagesHiddenInPersonalGroupView()
    {
        when(favorites.lockAccount(ALICE)).thenReturn(ALICE);
        ImGroupMember member = new ImGroupMember();
        member.setJoinMessageId(MESSAGE - 1);
        when(groups.requireActiveMember(GROUP, ALICE)).thenReturn(member);
        // 发送者隐藏或个人隐藏记录均由群消息可见性查询排除。
        when(groupMessages.selectVisibleMessage(GROUP, MESSAGE, ALICE, MESSAGE - 1)).thenReturn(null);
        assertUnavailable(ALICE, request(2));
    }

    @Test
    void shouldReturnExistingSnapshotAtLimitWithoutReopeningSource()
    {
        when(favorites.lockAccount(ALICE)).thenReturn(ALICE);
        when(favorites.selectBySource(ALICE, 2, MESSAGE)).thenReturn(savedFavorite(ALICE));
        when(favorites.countByUser(ALICE)).thenReturn(500L);
        ImMessageFavoriteVO retry = service.add(ALICE, request(2));
        assertThat(retry.getId()).isEqualTo(FAVORITE);
        assertThat(retry.getContent()).isEqualTo("收藏时内容");
        CreateImFavoriteRequest newMessage = request(2);
        newMessage.setMessageId(MESSAGE + 1);
        assertThatThrownBy(() -> service.add(ALICE, newMessage))
                .isInstanceOf(ServiceException.class).hasMessage("收藏已达 500 条，请先清理");
        verify(favorites, never()).insert(any(ImMessageFavorite.class));
        verifyNoInteractions(groups, groupMessages, messages, users);
    }

    @Test
    void shouldRecoverConcurrentDuplicateUsingStoredSnapshotRatherThanNewContent()
    {
        when(favorites.lockAccount(ALICE)).thenReturn(ALICE);
        when(favorites.countByUser(ALICE)).thenReturn(499L);
        when(favorites.selectVisiblePeer(ALICE, CONVERSATION)).thenReturn(BOB);
        when(messages.selectById(MESSAGE)).thenReturn(directMessage());
        when(favorites.insert(any(ImMessageFavorite.class))).thenThrow(new DuplicateKeyException("duplicate"));
        ImMessageFavorite winner = savedFavorite(ALICE);
        winner.setSourceType(1);
        when(favorites.selectCurrentBySource(ALICE, 1, MESSAGE)).thenReturn(winner);
        assertThat(service.add(ALICE, request(1))).isEqualTo(ImMessageFavoriteVO.from(winner));
    }

    @Test
    void shouldNotListOrDeleteAnotherUsersFavoritesEvenWhenSourceIsUnavailable()
    {
        AtomicReference<ImMessageFavorite> snapshot = new AtomicReference<>(savedFavorite(ALICE));
        when(favorites.selectFavoritePage(any(), eq(ALICE), isNull(), isNull())).thenAnswer(invocation -> {
            Page<ImMessageFavorite> page = invocation.getArgument(0);
            if (snapshot.get() != null)
            {
                page.setRecords(List.of(snapshot.get()));
                page.setTotal(1);
            }
            return page;
        });
        when(favorites.selectFavoritePage(any(), eq(BOB), isNull(), isNull())).thenAnswer(invocation -> invocation.getArgument(0));
        when(favorites.deleteOwned(BOB, FAVORITE)).thenReturn(0);
        when(favorites.deleteOwned(ALICE, FAVORITE)).thenAnswer(invocation -> snapshot.getAndSet(null) == null ? 0 : 1);

        assertThat(service.list(BOB, 1, 20, null, null).getRecords()).isEmpty();
        assertThatThrownBy(() -> service.delete(BOB, FAVORITE)).isInstanceOf(ServiceException.class)
                .hasMessage("收藏不存在");
        assertThat(service.list(ALICE, 1, 20, null, null).getRecords()).extracting(ImMessageFavoriteVO::getContent)
                .containsExactly("收藏时内容");
        service.delete(ALICE, FAVORITE);
        assertThat(service.list(ALICE, 1, 20, null, null).getRecords()).isEmpty();
        assertThatThrownBy(() -> service.delete(ALICE, FAVORITE)).hasMessage("收藏不存在");
        verifyNoInteractions(messages, groups, groupMessages);
    }

    @Test
    void shouldBoundPageSizeAndReturnFilteredPageMetadata()
    {
        when(favorites.selectFavoritePage(any(), eq(ALICE), eq("a!%b!_!!"), eq(2))).thenAnswer(invocation -> {
            Page<ImMessageFavorite> page = invocation.getArgument(0);
            page.setRecords(List.of(savedFavorite(ALICE)));
            page.setTotal(51);
            return page;
        });
        var result = service.list(ALICE, 0, 999, " a%b_! ", 2);
        assertThat(result.getPageNum()).isEqualTo(1);
        assertThat(result.getPageSize()).isEqualTo(50);
        assertThat(result.getTotal()).isEqualTo(51);
        assertThat(result.isHasMore()).isTrue();
        assertThat(result.getRecords()).extracting(ImMessageFavoriteVO::getId).containsExactly(FAVORITE);
    }

    @Test
    void shouldRejectInvalidSourceFilterLongKeywordAndMissingMessageId()
    {
        assertThatThrownBy(() -> service.list(ALICE, 1, 20, null, 0)).hasMessage("收藏来源类型不合法");
        assertThatThrownBy(() -> service.list(ALICE, 1, 20, "字".repeat(51), 1))
                .hasMessage("搜索关键词不能超过50个字符");
        CreateImFavoriteRequest request = request(1);
        request.setMessageId(null);
        assertUnavailable(ALICE, request);
    }

    private void assertUnavailable(long userId, CreateImFavoriteRequest request)
    {
        assertThatThrownBy(() -> service.add(userId, request)).isInstanceOf(ServiceException.class)
                .hasMessage("消息不可收藏");
        verify(favorites, never()).insert(any(ImMessageFavorite.class));
    }

    private static CreateImFavoriteRequest request(int type)
    {
        CreateImFavoriteRequest request = new CreateImFavoriteRequest();
        request.setSourceType(type);
        request.setMessageId(MESSAGE);
        if (type == 1)
        {
            request.setConversationId(CONVERSATION);
        }
        else
        {
            request.setGroupId(GROUP);
        }
        return request;
    }

    private static ImMessage directMessage()
    {
        ImMessage message = new ImMessage();
        message.setId(MESSAGE);
        message.setConversationId(CONVERSATION);
        message.setSenderId(ALICE);
        message.setReceiverId(BOB);
        message.setMsgType(1);
        message.setDelFlag("0");
        message.setContent("原消息");
        message.setSendTime(SEND_TIME);
        return message;
    }

    private static ImUserVO user(String username, String nickname, String avatar)
    {
        ImUserVO user = new ImUserVO();
        user.setUserName(username);
        user.setNickName(nickname);
        user.setAvatar(avatar);
        return user;
    }

    private static ImMessageFavorite savedFavorite(long userId)
    {
        ImMessageFavorite favorite = new ImMessageFavorite();
        favorite.setId(FAVORITE);
        favorite.setUserId(userId);
        favorite.setSourceType(2);
        favorite.setMessageId(MESSAGE);
        favorite.setContent("收藏时内容");
        return favorite;
    }
}
