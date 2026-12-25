package com.lxq.cloud.module.im.service;

import com.lxq.cloud.module.im.federation.ImFederationStore;
import com.lxq.cloud.module.im.mapper.ImMessageSearchMapper;
import com.lxq.cloud.module.im.vo.ImSearchHitVO;
import com.lxq.cloud.module.im.vo.ImSearchPageVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ImMessageSearchServiceTest
{
    private static final long USER = 7L;
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 12, 24, 9, 30, 0, 120_000_000);

    @Mock
    private ImMessageSearchMapper mapper;
    @Mock
    private ImFederationStore federation;
    @InjectMocks
    private ImMessageSearchService service;

    @Test
    void mergesBothSourcesByTimeAndContinuesInsideTheSameMillisecond()
    {
        when(mapper.searchDirect(USER, "周报", null, null, 3)).thenReturn(List.of(direct(9, TIME), direct(8, TIME.minusHours(1))));
        when(mapper.searchGroups(USER, "周报", null, null, 3)).thenReturn(List.of(group(5, 30, TIME.plusHours(1)), group(5, 20, TIME)));

        ImSearchPageVO page = service.search(USER, " 周报 ", 2, null);

        assertThat(page.records()).extracting(ImSearchHitVO::getMsgId).containsExactly(30L, 9L);
        assertThat(page.hasMore()).isTrue();
        assertThat(page.nextCursor()).isEqualTo("20261224093000120d9");

        // 停在单聊 9：同一毫秒的群消息 20 尚未返回，必须仍能取到
        when(mapper.searchDirect(USER, "周报", TIME, 9L, 3)).thenReturn(List.of(direct(8, TIME.minusHours(1))));
        when(mapper.searchGroups(USER, "周报", TIME, Long.MAX_VALUE, 3)).thenReturn(List.of(group(5, 20, TIME)));
        ImSearchPageVO next = service.search(USER, "周报", 2, page.nextCursor());
        assertThat(next.records()).extracting(ImSearchHitVO::getMsgId).containsExactly(20L, 8L);
        assertThat(next.hasMore()).isFalse();
        assertThat(next.nextCursor()).isNull();
    }

    @Test
    void continuingFromAGroupMessageSkipsDirectMessagesOfTheSameMillisecond()
    {
        service.search(USER, "a", 20, "20261224093000120g20");
        verify(mapper).searchDirect(USER, "a", TIME, 0L, 21);
        verify(mapper).searchGroups(USER, "a", TIME, 20L, 21);
    }

    @Test
    void wildcardsAreLiteralAndPageSizeIsBounded()
    {
        service.search(USER, "100%_!", 500, null);
        verify(mapper).searchDirect(USER, "100!%!_!!", null, null, 51);
    }

    @Test
    void rejectsEmptyKeywordAndForgedCursor()
    {
        assertThatThrownBy(() -> service.search(USER, "  ", 20, null)).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.search(USER, "长".repeat(51), 20, null)).hasMessageContaining("50");
        for (String cursor : List.of("1", "20261324093000120d9", "20261224093000120x9", "20261224093000120d9 or 1=1"))
        {
            assertThatThrownBy(() -> service.search(USER, "a", 20, cursor)).hasMessageContaining("无效的搜索位置");
        }
        verifyNoInteractions(mapper);
    }

    @Test
    void federatedDirectChatUsesThePeersNameAndIsLookedUpOnce()
    {
        when(mapper.searchGroups(USER, "a", null, null, 21)).thenReturn(List.of(group(6, 3, TIME), group(6, 2, TIME)));
        when(federation.findRoom(6L)).thenReturn(new ImFederationStore.Room(6L, "dm@peer", "peer.example", "mirror", false, "direct"));
        when(federation.directPeer(6L, USER)).thenReturn(new ImFederationStore.DirectPeer(8L, "bob@peer.example", "远端小博", null, "/a.png"));

        assertThat(service.search(USER, "a", 20, null).records())
                .extracting(ImSearchHitVO::getConversationName).containsOnly("远端小博");
        verify(federation, times(1)).directPeer(6L, USER);
    }

    private static ImSearchHitVO direct(long id, LocalDateTime time)
    {
        ImSearchHitVO hit = new ImSearchHitVO();
        hit.setConversationId(1L);
        hit.setMsgId(id);
        hit.setSendTime(time);
        return hit;
    }

    private static ImSearchHitVO group(long groupId, long id, LocalDateTime time)
    {
        ImSearchHitVO hit = direct(id, time);
        hit.setConversationId(null);
        hit.setGroupId(groupId);
        return hit;
    }
}
