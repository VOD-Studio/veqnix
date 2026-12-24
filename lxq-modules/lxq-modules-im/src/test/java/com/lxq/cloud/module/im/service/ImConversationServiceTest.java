package com.lxq.cloud.module.im.service;

import com.lxq.cloud.module.im.entity.ImConversation;
import com.lxq.cloud.module.im.event.ImConversationPinChangedEvent;
import com.lxq.cloud.module.im.event.ImVisibilityChangedEvent;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.mapper.ImConversationMapper;
import com.lxq.cloud.module.im.vo.ImConversationPinVO;
import com.lxq.cloud.module.im.vo.ImConversationVO;
import com.lxq.cloud.module.im.vo.ImUnreadCount;
import com.lxq.cloud.module.im.vo.ImUnreadVO;
import com.lxq.cloud.module.im.vo.ImVisibilityVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 一对一会话参与者归一化与输入校验测试。
 */
@ExtendWith(MockitoExtension.class)
class ImConversationServiceTest
{
    @Mock
    private ImConversationMapper conversationMapper;

    @Mock
    private ImUserService userService;

    @Mock
    private ImOnlineService onlineService;

    @Mock
    private ImGroupService groupService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private ImConversationService conversationService;

    @Test
    void shouldReopenAnExistingConversationOnlyForTheRequester()
    {
        when(conversationMapper.insertOrGetId(any(ImConversation.class))).thenAnswer(invocation -> {
            invocation.<ImConversation>getArgument(0).setId(21L);
            return 1;
        });
        ImConversationVO view = new ImConversationVO();
        view.setConversationId(21L);
        view.setPeerUserId(9L);
        when(conversationMapper.setHiddenForUser(21L, 3L, false)).thenReturn(1);
        when(conversationMapper.selectConversationForUser(3L, 21L)).thenReturn(view);

        assertThat(conversationService.createOrGet(3L, 9L).getConversationId()).isEqualTo(21L);

        verify(eventPublisher).publishEvent(new ImVisibilityChangedEvent(3L, new ImVisibilityVO(21L, null, null, false)));
        verify(conversationMapper, never()).setHiddenForUser(21L, 9L, false);
    }

    @Test
    void shouldAlwaysStoreSmallerUserIdAsUserA()
    {
        when(conversationMapper.insertOrGetId(any(ImConversation.class))).thenAnswer(invocation -> {
            invocation.<ImConversation>getArgument(0).setId(21L);
            return 1;
        });

        ImConversation result = conversationService.getOrCreateEntity(9L, 3L);

        assertThat(result.getId()).isEqualTo(21L);
        ArgumentCaptor<ImConversation> captor = ArgumentCaptor.forClass(ImConversation.class);
        verify(conversationMapper).insertOrGetId(captor.capture());
        assertThat(captor.getValue().getUserAId()).isEqualTo(3L);
        assertThat(captor.getValue().getUserBId()).isEqualTo(9L);
        verify(userService).getAvailableUser(9L);
        verify(userService).getAvailableUser(3L);
    }

    @Test
    void shouldRejectConversationWithSelf()
    {
        assertThatThrownBy(() -> conversationService.getOrCreateEntity(7L, 7L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不能与自己创建会话");
        verify(conversationMapper, never()).insertOrGetId(any());
        verify(userService, never()).getAvailableUser(any());
    }

    @Test
    void pinReturnsTheCurrentUsersViewAndOnlyNotifiesOnAnActualChange()
    {
        LocalDateTime pinnedAt = LocalDateTime.of(2026, 12, 7, 12, 30);
        ImConversationVO view = conversation(21L, 9L, pinnedAt);
        when(conversationMapper.selectConversationForUser(3L, 21L)).thenReturn(view);
        when(conversationMapper.setPinnedForUser(21L, 3L, true)).thenReturn(1, 0);

        assertThat(conversationService.setPinned(3L, 21L, true).getPinnedAt()).isEqualTo(pinnedAt);
        assertThat(conversationService.setPinned(3L, 21L, true).getPinnedAt()).isEqualTo(pinnedAt);

        verify(eventPublisher).publishEvent(new ImConversationPinChangedEvent(3L,
                new ImConversationPinVO(21L, null, pinnedAt)));
    }

    @Test
    void rejectsPinningAnInaccessibleConversation()
    {
        assertThatThrownBy(() -> conversationService.setPinned(3L, 21L, true))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("无权访问");
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void pinnedConversationsPrecedeOnlineUnpinnedConversations()
    {
        LocalDateTime pinnedAt = LocalDateTime.of(2026, 12, 7, 12, 30);
        when(conversationMapper.selectConversationList(3L)).thenReturn(new ArrayList<>(List.of(
                conversation(21L, 9L, null),
                conversation(22L, 10L, pinnedAt),
                conversation(23L, 11L, pinnedAt.plusMinutes(1)))));
        when(onlineService.onlineUserIds(List.of(9L, 10L, 11L))).thenReturn(Set.of(9L));

        assertThat(conversationService.list(3L)).extracting(ImConversationVO::getConversationId)
                .containsExactly(23L, 22L, 21L);
    }

    @Test
    void unreadSummaryKeepsHiddenPeerTotalsWithoutFetchingConversationDetails()
    {
        when(conversationMapper.selectUnreadCounts(7L))
                .thenReturn(List.of(unread(11L, 3, true), unread(12L, 5, false)));
        when(groupService.unreadCounts(7L)).thenReturn(List.of(unread(11L, 2, true)));

        ImUnreadVO summary = conversationService.unreadSummary(7L);

        assertThat(summary.getTotal()).isEqualTo(10);
        assertThat(summary.getConversations()).containsOnlyKeys(11L).containsEntry(11L, 3);
        assertThat(summary.getGroups()).containsOnlyKeys(11L).containsEntry(11L, 2);
        verify(conversationMapper, never()).selectConversationList(any());
        verify(groupService, never()).groupConversations(any());
        verifyNoInteractions(onlineService);
    }

    private ImConversationVO conversation(Long id, Long peerId, LocalDateTime pinnedAt)
    {
        ImConversationVO result = new ImConversationVO();
        result.setConversationId(id);
        result.setPeerUserId(peerId);
        result.setPinnedAt(pinnedAt);
        return result;
    }

    private ImUnreadCount unread(Long id, int unreadCount, boolean visible)
    {
        ImUnreadCount result = new ImUnreadCount();
        result.setId(id);
        result.setUnreadCount(unreadCount);
        result.setVisible(visible);
        return result;
    }
}
