package com.lxq.cloud.module.game.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.dto.InviteRequest;
import com.lxq.cloud.module.game.entity.GameInvite;
import com.lxq.cloud.module.game.entity.GameMove;
import com.lxq.cloud.module.game.entity.GameRoom;
import com.lxq.cloud.module.game.mapper.GameInviteMapper;
import com.lxq.cloud.module.game.mapper.GameMoveMapper;
import com.lxq.cloud.module.game.mapper.GameRoomMapper;
import com.lxq.cloud.module.game.mapper.GameTypeMapper;
import com.lxq.cloud.module.game.rule.GameRuleRegistry;
import com.lxq.cloud.module.game.rule.GomokuRuleService;
import com.lxq.cloud.module.game.vo.GameMoveOutcomeVO;
import com.lxq.cloud.module.game.vo.GameRematchVO;
import com.lxq.cloud.module.game.vo.GameRoomVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 对局房间服务测试：轮次校验、归属校验、终局固化、断线判胜、再来一局黑白互换。
 */
@ExtendWith(MockitoExtension.class)
class GameRoomServiceTest
{
    private static final Long BLACK_USER = 101L;

    private static final Long WHITE_USER = 102L;

    private static final Long ROOM_ID = 9L;

    @Mock
    private GameTypeMapper typeMapper;

    @Mock
    private GameRoomMapper roomMapper;

    @Mock
    private GameMoveMapper moveMapper;

    @Mock
    private GameInviteMapper inviteMapper;

    @Mock
    private GamePresenceService presenceService;

    @Mock
    private GameUserStatService statService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Spy
    private GameRuleRegistry ruleRegistry = new GameRuleRegistry(List.of(new GomokuRuleService()));

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    private GameRoomService roomService;

    @Test
    void activeRoomListLoadsAllPlayingBoardsInOneQuery()
    {
        GameRoomVO first = roomView(9L, "PLAYING");
        GameRoomVO second = roomView(10L, "PLAYING");
        GameRoomVO waiting = roomView(11L, "WAITING");
        GameMove firstMove = new GameMove();
        firstMove.setRoomId(9L);
        firstMove.setColor(1);
        firstMove.setX(2);
        firstMove.setY(2);
        GameMove secondMove = new GameMove();
        secondMove.setRoomId(10L);
        secondMove.setColor(2);
        secondMove.setX(3);
        secondMove.setY(3);

        when(roomMapper.selectActiveByUser(BLACK_USER)).thenReturn(List.of(first, second, waiting));
        when(moveMapper.selectBoardMovesByRooms(List.of(9L, 10L))).thenReturn(List.of(firstMove, secondMove));

        assertThat(roomService.myActiveRooms(BLACK_USER)).containsExactly(first, second, waiting);

        assertThat(first.getBoard().get(2).get(2)).isEqualTo(1);
        assertThat(first.getBoard().get(3).get(3)).isEqualTo(0);
        assertThat(second.getBoard().get(3).get(3)).isEqualTo(2);
        assertThat(waiting.getBoard().get(2).get(2)).isEqualTo(0);
        verify(moveMapper).selectBoardMovesByRooms(List.of(9L, 10L));
        verify(moveMapper, never()).selectByRoomAsc(any());
    }

    private GameRoomVO roomView(Long roomId, String status)
    {
        GameRoomVO view = new GameRoomVO();
        view.setRoomId(roomId);
        view.setBoardSize(15);
        view.setGameType("gomoku");
        view.setBlackPlayerId(BLACK_USER);
        view.setWhitePlayerId(WHITE_USER);
        view.setStatus(status);
        return view;
    }

    @Test
    void moveRejectsWhenNotYourTurn()
    {
        when(roomMapper.selectById(ROOM_ID)).thenReturn(playingRoom(2));

        assertThatThrownBy(() -> roomService.move(BLACK_USER, ROOM_ID, 7, 7))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("还没轮到你落子");
        verify(moveMapper, never()).insert(any(GameMove.class));
    }

    @Test
    void moveRejectsNonPlayer()
    {
        when(roomMapper.selectById(ROOM_ID)).thenReturn(playingRoom(1));

        assertThatThrownBy(() -> roomService.move(999L, ROOM_ID, 7, 7))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("你不是本局对局方");
    }

    @Test
    void moveRejectsWhenRoomNotPlaying()
    {
        GameRoom room = playingRoom(1);
        room.setStatus("FINISHED");
        when(roomMapper.selectById(ROOM_ID)).thenReturn(room);

        assertThatThrownBy(() -> roomService.move(BLACK_USER, ROOM_ID, 7, 7))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("对局未在进行中");
    }

    @Test
    void moveAdvancesTurnOnNormalPlacement()
    {
        when(roomMapper.selectById(ROOM_ID)).thenReturn(playingRoom(1));
        when(moveMapper.selectByRoomAsc(ROOM_ID)).thenReturn(List.of());
        when(moveMapper.insert(any(GameMove.class))).thenAnswer(invocation -> {
            invocation.<GameMove>getArgument(0).setId(1L);
            return 1;
        });
        when(roomMapper.advanceTurn(ROOM_ID, 1, 2, 1)).thenReturn(1);

        GameMoveOutcomeVO outcome = roomService.move(BLACK_USER, ROOM_ID, 7, 7);

        assertThat(outcome.getMade().getMove().getMoveNo()).isEqualTo(1);
        assertThat(outcome.getMade().getCurrentTurn()).isEqualTo(2);
        assertThat(outcome.getOver()).isNull();
        ArgumentCaptor<GameMove> captor = ArgumentCaptor.forClass(GameMove.class);
        verify(moveMapper).insert(captor.capture());
        assertThat(captor.getValue().getColor()).isEqualTo(1);
        assertThat(captor.getValue().getPlayerId()).isEqualTo(BLACK_USER);
        verify(roomMapper, never()).finishRoom(anyLong(), anyString(), any(), any(), anyString(), anyInt());
    }

    @Test
    void moveFinishesRoomOnFiveInRow()
    {
        // 黑已连 4（横向 (3,7)~(6,7)），轮黑，落 (7,7) 成五
        GameRoom room = playingRoom(1);
        room.setMoveCount(7);
        GameRoom finished = playingRoom(null);
        finished.setStatus("FINISHED");
        finished.setResult("BLACK_WIN");
        finished.setWinnerId(BLACK_USER);
        finished.setMoveCount(8);
        when(roomMapper.selectById(ROOM_ID)).thenReturn(room, finished);
        when(moveMapper.selectByRoomAsc(ROOM_ID)).thenReturn(List.of(
                move(1, BLACK_USER, 1, 3, 7), move(2, WHITE_USER, 2, 3, 8),
                move(3, BLACK_USER, 1, 4, 7), move(4, WHITE_USER, 2, 4, 8),
                move(5, BLACK_USER, 1, 5, 7), move(6, WHITE_USER, 2, 5, 8),
                move(7, BLACK_USER, 1, 6, 7)));
        when(moveMapper.insert(any(GameMove.class))).thenAnswer(invocation -> {
            invocation.<GameMove>getArgument(0).setId(8L);
            return 1;
        });
        when(roomMapper.finishRoom(eq(ROOM_ID), eq("BLACK_WIN"), eq(BLACK_USER),
                any(), anyString(), eq(8))).thenReturn(1);
        when(roomMapper.selectRoomDetail(ROOM_ID)).thenReturn(null);

        GameMoveOutcomeVO outcome = roomService.move(BLACK_USER, ROOM_ID, 7, 7);

        assertThat(outcome.getOver()).isNotNull();
        assertThat(outcome.getOver().getResult()).isEqualTo("BLACK_WIN");
        assertThat(outcome.getMade().getCurrentTurn()).isNull();
        verify(roomMapper, never()).advanceTurn(anyLong(), anyInt(), anyInt(), anyInt());
    }

    @Test
    void resignAwardsOpponent()
    {
        GameRoom room = playingRoom(1);
        room.setMoveCount(5);
        GameRoom finished = playingRoom(null);
        finished.setStatus("FINISHED");
        finished.setResult("BLACK_RESIGN");
        finished.setWinnerId(WHITE_USER);
        finished.setMoveCount(5);
        when(roomMapper.selectById(ROOM_ID)).thenReturn(room, finished);
        when(moveMapper.selectByRoomAsc(ROOM_ID)).thenReturn(List.of());
        when(roomMapper.finishRoom(eq(ROOM_ID), eq("BLACK_RESIGN"), eq(WHITE_USER),
                any(), anyString(), eq(5))).thenReturn(1);
        when(roomMapper.selectRoomDetail(ROOM_ID)).thenReturn(null);

        var over = roomService.resign(BLACK_USER, ROOM_ID);

        assertThat(over.getResult()).isEqualTo("BLACK_RESIGN");
        assertThat(over.getWinnerId()).isEqualTo(WHITE_USER);
        verify(eventPublisher).publishEvent(any(com.lxq.common.core.event.UserModifiedEvent.class));
    }

    @Test
    void claimTimeoutRequiresOpponentOfflineBeyondThreshold()
    {
        GameRoom room = playingRoom(1);
        room.setMoveCount(3);
        when(roomMapper.selectById(ROOM_ID)).thenReturn(room);
        when(presenceService.isOfflineBeyondThreshold(WHITE_USER)).thenReturn(false);

        assertThatThrownBy(() -> roomService.claimTimeout(BLACK_USER, ROOM_ID))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("离线时长不足");
        verify(roomMapper, never()).finishRoom(anyLong(), anyString(), any(), any(), anyString(), anyInt());
    }

    @Test
    void claimTimeoutAwardsClaimerWhenOpponentGone()
    {
        GameRoom room = playingRoom(1);
        room.setMoveCount(3);
        GameRoom finished = playingRoom(null);
        finished.setStatus("FINISHED");
        finished.setResult("WHITE_TIMEOUT");
        finished.setWinnerId(BLACK_USER);
        finished.setMoveCount(3);
        when(roomMapper.selectById(ROOM_ID)).thenReturn(room, finished);
        when(presenceService.isOfflineBeyondThreshold(WHITE_USER)).thenReturn(true);
        when(moveMapper.selectByRoomAsc(ROOM_ID)).thenReturn(List.of());
        when(roomMapper.finishRoom(eq(ROOM_ID), eq("WHITE_TIMEOUT"), eq(BLACK_USER),
                any(), anyString(), eq(3))).thenReturn(1);
        when(roomMapper.selectRoomDetail(ROOM_ID)).thenReturn(null);

        var over = roomService.claimTimeout(BLACK_USER, ROOM_ID);

        assertThat(over.getResult()).isEqualTo("WHITE_TIMEOUT");
        assertThat(over.getWinnerId()).isEqualTo(BLACK_USER);
    }

    @Test
    void rematchCreatesNewRoomWithSwappedColorsWhenBothConfirmed()
    {
        GameRoom finished = playingRoom(null);
        finished.setStatus("FINISHED");
        finished.setResult("BLACK_WIN");
        finished.setWinnerId(BLACK_USER);
        finished.setRematchBlack(1);
        GameRoom fresh = playingRoom(null);
        fresh.setStatus("FINISHED");
        fresh.setRematchBlack(1);
        fresh.setRematchWhite(1);
        when(roomMapper.selectById(ROOM_ID)).thenReturn(finished, fresh);
        when(roomMapper.markRematch(ROOM_ID, 0, 1)).thenReturn(1);
        when(roomMapper.insert(any(GameRoom.class))).thenAnswer(invocation -> {
            invocation.<GameRoom>getArgument(0).setId(66L);
            return 1;
        });

        GameRematchVO rematch = roomService.rematch(WHITE_USER, ROOM_ID);

        assertThat(rematch.getNewRoomId()).isEqualTo(66L);
        ArgumentCaptor<GameRoom> captor = ArgumentCaptor.forClass(GameRoom.class);
        verify(roomMapper).insert(captor.capture());
        GameRoom newRoom = captor.getValue();
        assertThat(newRoom.getBlackPlayerId()).isEqualTo(WHITE_USER);
        assertThat(newRoom.getWhitePlayerId()).isEqualTo(BLACK_USER);
        assertThat(newRoom.getStatus()).isEqualTo("PLAYING");
        assertThat(newRoom.getCurrentTurn()).isEqualTo(1);
    }

    @Test
    void rematchRejectedBeforeGameFinished()
    {
        when(roomMapper.selectById(ROOM_ID)).thenReturn(playingRoom(1));

        assertThatThrownBy(() -> roomService.rematch(BLACK_USER, ROOM_ID))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("对局尚未结束");
    }

    @Test
    void inviteRejectedForNonOwner()
    {
        when(roomMapper.selectById(ROOM_ID)).thenReturn(waitingRoom());

        InviteRequest request = new InviteRequest();
        request.setInviteeId(WHITE_USER);
        assertThatThrownBy(() -> roomService.invite(WHITE_USER, ROOM_ID, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("只有房主");
    }

    @Test
    void inviteRejectedForSelf()
    {
        when(roomMapper.selectById(ROOM_ID)).thenReturn(waitingRoom());

        InviteRequest request = new InviteRequest();
        request.setInviteeId(BLACK_USER);
        assertThatThrownBy(() -> roomService.invite(BLACK_USER, ROOM_ID, request))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不能邀请自己");
    }

    @Test
    void inviteCreatesPendingAndMarksRoomInviting()
    {
        GameRoom room = waitingRoom();
        when(roomMapper.selectById(ROOM_ID)).thenReturn(room);
        when(roomMapper.selectAvailableUserId(WHITE_USER)).thenReturn(WHITE_USER);
        when(inviteMapper.selectPendingByRoom(ROOM_ID)).thenReturn(null);
        when(inviteMapper.insert(any(GameInvite.class))).thenAnswer(invocation -> {
            invocation.<GameInvite>getArgument(0).setId(31L);
            return 1;
        });
        when(inviteMapper.selectPendingByInvitee(WHITE_USER)).thenReturn(List.of());

        InviteRequest request = new InviteRequest();
        request.setInviteeId(WHITE_USER);
        var invite = roomService.invite(BLACK_USER, ROOM_ID, request);

        assertThat(invite.getStatus()).isEqualTo("PENDING");
        assertThat(room.getStatus()).isEqualTo("INVITING");
        verify(eventPublisher).publishEvent(any(com.lxq.common.core.event.UserModifiedEvent.class));
    }

    private GameRoom playingRoom(Integer currentTurn)
    {
        GameRoom room = new GameRoom();
        room.setId(ROOM_ID);
        room.setRoomNo("G20260914TEST");
        room.setGameType("gomoku");
        room.setOwnerId(BLACK_USER);
        room.setBlackPlayerId(BLACK_USER);
        room.setWhitePlayerId(WHITE_USER);
        room.setStatus("PLAYING");
        room.setBoardSize(15);
        room.setCurrentTurn(currentTurn);
        room.setMoveCount(0);
        room.setRematchBlack(0);
        room.setRematchWhite(0);
        room.setStartTime(LocalDateTime.now());
        return room;
    }

    private GameRoom waitingRoom()
    {
        GameRoom room = new GameRoom();
        room.setId(ROOM_ID);
        room.setRoomNo("G20260914TEST");
        room.setGameType("gomoku");
        room.setOwnerId(BLACK_USER);
        room.setStatus("WAITING");
        room.setBoardSize(15);
        room.setMoveCount(0);
        room.setRematchBlack(0);
        room.setRematchWhite(0);
        return room;
    }

    private GameMove move(int moveNo, long playerId, int color, int x, int y)
    {
        GameMove move = new GameMove();
        move.setId((long) moveNo);
        move.setRoomId(ROOM_ID);
        move.setPlayerId(playerId);
        move.setColor(color);
        move.setX(x);
        move.setY(y);
        move.setMoveNo(moveNo);
        return move;
    }
}
