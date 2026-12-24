package com.lxq.cloud.module.game.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.dto.DdzActionRequest;
import com.lxq.cloud.module.game.entity.GameDdzMove;
import com.lxq.cloud.module.game.entity.GameDdzRoom;
import com.lxq.cloud.module.game.entity.GameDdzSeat;
import com.lxq.cloud.module.game.enums.DdzRoomStatus;
import com.lxq.cloud.module.game.mapper.DdzInviteMapper;
import com.lxq.cloud.module.game.mapper.GameDdzMoveMapper;
import com.lxq.cloud.module.game.mapper.GameDdzRoomMapper;
import com.lxq.cloud.module.game.mapper.GameDdzRoomMessageMapper;
import com.lxq.cloud.module.game.mapper.GameDdzSeatMapper;
import com.lxq.cloud.module.game.mapper.GameInviteMapper;
import com.lxq.cloud.module.game.mapper.GameTypeMapper;
import com.lxq.cloud.module.game.vo.DdzActionOutcome;
import com.lxq.cloud.module.game.vo.DdzSeatVO;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 斗地主房间服务测试：叫分校验/定地主/全不叫重发、出牌校验（手牌归属/压制/首出不能过）、
 * 终局结算（春天倍数+战绩累计+通知）、超时自动过牌。重放数据用真实 DEAL JSON 构造，
 * 与生产同一解析路径；手牌为测试定制的极小牌局（重放不校验张数）。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DdzRoomServiceTest
{
    private static final Long USER_0 = 101L;

    private static final Long USER_1 = 102L;

    private static final Long USER_2 = 103L;

    private static final Long ROOM_ID = 9L;

    @Mock
    private GameDdzRoomMapper roomMapper;

    @Mock
    private GameDdzSeatMapper seatMapper;

    @Mock
    private GameDdzMoveMapper moveMapper;

    @Mock
    private DdzInviteMapper ddzInviteMapper;

    @Mock
    private GameInviteMapper inviteMapper;

    @Mock
    private GameDdzRoomMessageMapper messageMapper;

    @Mock
    private GameTypeMapper typeMapper;

    @Mock
    private GameUserStatService statService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    private DdzRoomService roomService;

    // ==================== 夹具构造 ====================

    private GameDdzRoom room(String status, Integer currentSeat, int moveCount)
    {
        GameDdzRoom room = new GameDdzRoom();
        room.setId(ROOM_ID);
        room.setRoomNo("D26091500000001");
        room.setGameType("ddz");
        room.setPlayerMode(3);
        room.setOwnerId(USER_0);
        room.setStatus(status);
        room.setRoundNo(1);
        room.setCurrentSeat(currentSeat);
        room.setMoveCount(moveCount);
        room.setSpringFlag(0);
        return room;
    }

    private GameDdzSeat seat(int seatNo, Long userId)
    {
        GameDdzSeat seat = new GameDdzSeat();
        seat.setId((long) seatNo + 1);
        seat.setRoomId(ROOM_ID);
        seat.setSeatNo(seatNo);
        seat.setUserId(userId);
        seat.setRole(GameDdzSeat.ROLE_UNSET);
        seat.setIsWinner(0);
        seat.setRematch(0);
        return seat;
    }

    /** 座位实体（landlordSeat 定角色；-1 表示全未定） */
    private List<GameDdzSeat> seats(int landlordSeat)
    {
        List<GameDdzSeat> seats = new ArrayList<>(List.of(seat(0, USER_0), seat(1, USER_1), seat(2, USER_2)));
        for (GameDdzSeat seat : seats)
        {
            if (landlordSeat < 0)
            {
                seat.setRole(GameDdzSeat.ROLE_UNSET);
            }
            else
            {
                seat.setRole(seat.getSeatNo() == landlordSeat
                        ? GameDdzSeat.ROLE_LANDLORD : GameDdzSeat.ROLE_FARMER);
            }
        }
        return seats;
    }

    private GameDdzMove dealMove(Map<Integer, List<Integer>> hands, List<Integer> bottom, int moveNo)
    {
        GameDdzMove move = new GameDdzMove();
        move.setRoomId(ROOM_ID);
        move.setRoundNo(1);
        move.setMoveNo(moveNo);
        move.setAction(GameDdzMove.ACTION_DEAL);
        Map<String, List<Integer>> handsJson = new LinkedHashMap<>();
        hands.forEach((seatNo, cards) -> handsJson.put(String.valueOf(seatNo), cards));
        move.setCardsJson(writeValue(Map.of("hands", handsJson, "bottom", bottom)));
        return move;
    }

    private GameDdzMove bidMove(int seatNo, int score, int moveNo)
    {
        GameDdzMove move = new GameDdzMove();
        move.setRoomId(ROOM_ID);
        move.setRoundNo(1);
        move.setMoveNo(moveNo);
        move.setSeatNo(seatNo);
        move.setUserId(seatNo == 0 ? USER_0 : seatNo == 1 ? USER_1 : USER_2);
        move.setAction(GameDdzMove.ACTION_BID);
        move.setBidScore(score);
        move.setAutoFlag(0);
        return move;
    }

    private GameDdzMove playMove(int seatNo, List<Integer> cards, int moveNo)
    {
        GameDdzMove move = new GameDdzMove();
        move.setRoomId(ROOM_ID);
        move.setRoundNo(1);
        move.setMoveNo(moveNo);
        move.setSeatNo(seatNo);
        move.setUserId(seatNo == 0 ? USER_0 : seatNo == 1 ? USER_1 : USER_2);
        move.setAction(GameDdzMove.ACTION_PLAY);
        move.setCardsJson(writeValue(cards));
        move.setAutoFlag(0);
        return move;
    }

    private GameDdzMove passMove(int seatNo, int moveNo)
    {
        GameDdzMove move = new GameDdzMove();
        move.setRoomId(ROOM_ID);
        move.setRoundNo(1);
        move.setMoveNo(moveNo);
        move.setSeatNo(seatNo);
        move.setUserId(seatNo == 0 ? USER_0 : seatNo == 1 ? USER_1 : USER_2);
        move.setAction(GameDdzMove.ACTION_PASS);
        move.setAutoFlag(0);
        return move;
    }

    /** 标准出牌局夹具：seat0 地主（44=A 加底牌 48），已出 A 单张；seat1 手 Q(36)、seat2 手 K(40) */
    private List<GameDdzMove> ledByLandlord()
    {
        return new ArrayList<>(List.of(
                dealMove(Map.of(0, List.of(44), 1, List.of(36), 2, List.of(40)), List.of(48), 1),
                bidMove(0, 3, 2),
                playMove(0, List.of(44), 3)));
    }

    private String writeValue(Object value)
    {
        try
        {
            return new ObjectMapper().writeValueAsString(value);
        }
        catch (Exception exception)
        {
            throw new IllegalStateException(exception);
        }
    }

    /** 通用桩：房间/座位列表/动作序列/插入与座位更新（selectOne 按用例单独打桩） */
    private void stubCommon(GameDdzRoom room, List<GameDdzSeat> seats, List<GameDdzMove> moves)
    {
        when(roomMapper.selectById(ROOM_ID)).thenReturn(room);
        when(seatMapper.selectList(any())).thenReturn(seats);
        List<DdzSeatVO> views = new ArrayList<>();
        for (GameDdzSeat seat : seats)
        {
            DdzSeatVO view = new DdzSeatVO();
            view.setRoomId(seat.getRoomId());
            view.setSeatNo(seat.getSeatNo());
            view.setUserId(seat.getUserId());
            view.setRole(seat.getRole());
            view.setBidScore(seat.getBidScore());
            view.setIsWinner(seat.getIsWinner());
            view.setRematch(seat.getRematch());
            views.add(view);
        }
        when(seatMapper.selectSeatsWithUser(ROOM_ID)).thenReturn(views);
        when(moveMapper.selectByRoomAsc(ROOM_ID)).thenReturn(moves);
        when(moveMapper.insert(any(GameDdzMove.class))).thenAnswer(invocation -> {
            invocation.<GameDdzMove>getArgument(0).setId(1L);
            return 1;
        });
        when(seatMapper.updateById(any(GameDdzSeat.class))).thenReturn(1);
    }

    private DdzActionRequest bid(int score)
    {
        DdzActionRequest request = new DdzActionRequest();
        request.setAction("bid");
        request.setBidScore(score);
        return request;
    }

    private DdzActionRequest play(int... cards)
    {
        DdzActionRequest request = new DdzActionRequest();
        request.setAction("play");
        List<Integer> list = new ArrayList<>();
        for (int card : cards)
        {
            list.add(card);
        }
        request.setCards(list);
        return request;
    }

    private DdzActionRequest pass()
    {
        DdzActionRequest request = new DdzActionRequest();
        request.setAction("pass");
        return request;
    }

    // ==================== 叫分 ====================

    @Test
    void bidRejectsWhenNotYourTurn()
    {
        GameDdzRoom room = room(DdzRoomStatus.BIDDING.name(), 1, 1);
        List<GameDdzMove> moves = List.of(
                dealMove(Map.of(0, List.of(3), 1, List.of(4), 2, List.of(5)), List.of(48), 1));
        stubCommon(room, seats(-1), moves);
        when(seatMapper.selectOne(any())).thenReturn(seat(0, USER_0));

        assertThatThrownBy(() -> roomService.action(USER_0, ROOM_ID, bid(1)))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("还没轮到你叫分");
        verify(moveMapper, never()).insert(any(GameDdzMove.class));
    }

    @Test
    void bidRejectsScoreNotHigherThanPrevious()
    {
        // 2 号座位已叫 2 分，0 号座位跟 1 分应被拒
        List<GameDdzMove> moves = List.of(
                dealMove(Map.of(0, List.of(3), 1, List.of(4), 2, List.of(5)), List.of(48), 1),
                bidMove(2, 2, 2));
        GameDdzRoom room = room(DdzRoomStatus.BIDDING.name(), 0, 2);
        stubCommon(room, seats(-1), moves);
        when(seatMapper.selectOne(any())).thenReturn(seat(0, USER_0));

        assertThatThrownBy(() -> roomService.action(USER_0, ROOM_ID, bid(1)))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("叫分必须高于前一家");
    }

    @Test
    void bidThreeImmediatelyStartsPlayingWithRoles()
    {
        List<GameDdzMove> moves = List.of(
                dealMove(Map.of(0, List.of(3), 1, List.of(4), 2, List.of(5)), List.of(48), 1),
                bidMove(1, 1, 2));
        GameDdzRoom room = room(DdzRoomStatus.BIDDING.name(), 2, 2);
        stubCommon(room, seats(-1), moves);
        when(seatMapper.selectOne(any())).thenReturn(seat(2, USER_2));
        when(roomMapper.startPlaying(eq(ROOM_ID), eq(2), eq(2), eq(2), eq(3), any(), eq(3))).thenReturn(1);

        DdzActionOutcome outcome = roomService.action(USER_2, ROOM_ID, bid(3));

        assertThat(outcome.getEventAction()).isEqualTo("started");
        // 2 号座位叫 3 立即定地主，三个座位角色全部落库（1 地主 / 2 农民）
        verify(roomMapper).startPlaying(eq(ROOM_ID), eq(2), eq(2), eq(2), eq(3), any(), eq(3));
        verify(seatMapper, atLeastOnce()).updateById(any(GameDdzSeat.class));
    }

    @Test
    void allPassBiddingRedeals()
    {
        // 前两家不叫、0 号座位（最后叫分者）也不叫 → 全不叫重新发牌（BID+DEAL 两行，move_count 推进到 5）
        List<GameDdzMove> moves = List.of(
                dealMove(Map.of(0, List.of(3), 1, List.of(4), 2, List.of(5)), List.of(48), 1),
                bidMove(1, 0, 2),
                bidMove(2, 0, 3));
        GameDdzRoom room = room(DdzRoomStatus.BIDDING.name(), 0, 3);
        stubCommon(room, seats(-1), moves);
        when(seatMapper.selectOne(any())).thenReturn(seat(0, USER_0));
        when(roomMapper.startBidding(eq(ROOM_ID), eq(DdzRoomStatus.BIDDING.name()), eq(3), eq(2), anyInt(),
                any(), eq(5), any())).thenReturn(1);

        DdzActionOutcome outcome = roomService.action(USER_0, ROOM_ID, bid(0));

        assertThat(outcome.getEventAction()).isEqualTo("redealt");
        verify(roomMapper).startBidding(eq(ROOM_ID), eq(DdzRoomStatus.BIDDING.name()), eq(3), eq(2), anyInt(),
                any(), eq(5), any());
    }

    @Test
    void allPassBiddingForcesRandomLandlordAtThirdRound()
    {
        // 第 3 轮（round_no=3）仍全不叫 → 随机指定地主按 3 分开局（追加 BID(3,auto) 日志），不再重发
        List<GameDdzMove> moves = new ArrayList<>(List.of(
                dealMove(Map.of(0, List.of(3), 1, List.of(4), 2, List.of(5)), List.of(48), 1),
                bidMove(1, 0, 2),
                bidMove(2, 0, 3)));
        moves.forEach(move -> move.setRoundNo(3));
        GameDdzRoom room = room(DdzRoomStatus.BIDDING.name(), 0, 3);
        room.setRoundNo(3);
        stubCommon(room, seats(-1), moves);
        when(seatMapper.selectOne(any())).thenReturn(seat(0, USER_0));
        // 强制地主随机座位 ∈[0,3)、叫分 3；两行 BID 后 move_count 推进到 5
        when(roomMapper.startPlaying(eq(ROOM_ID), eq(0), eq(3), org.mockito.ArgumentMatchers.anyInt(),
                eq(3), any(), eq(5))).thenReturn(1);

        DdzActionOutcome outcome = roomService.action(USER_0, ROOM_ID, bid(0));

        assertThat(outcome.getEventAction()).isEqualTo("started");
        verify(roomMapper).startPlaying(eq(ROOM_ID), eq(0), eq(3), org.mockito.ArgumentMatchers.anyInt(),
                eq(3), any(), eq(5));
        verify(roomMapper, never()).startBidding(any(), any(), anyInt(), anyInt(), anyInt(), any(), anyInt(), any());
    }

    // ==================== 出牌与过牌 ====================

    @Test
    void playRejectsCardsNotInHand()
    {
        GameDdzRoom room = room(DdzRoomStatus.PLAYING.name(), 1, 3);
        stubCommon(room, seats(0), ledByLandlord());
        when(seatMapper.selectOne(any())).thenReturn(seat(1, USER_1));

        assertThatThrownBy(() -> roomService.action(USER_1, ROOM_ID, play(99)))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不在你的手牌中");
    }

    @Test
    void playRejectsWhenCannotBeatLastCombo()
    {
        // 地主出了 A(44)，1 号座位手里只有 Q(36)，压不过
        GameDdzRoom room = room(DdzRoomStatus.PLAYING.name(), 1, 3);
        stubCommon(room, seats(0), ledByLandlord());
        when(seatMapper.selectOne(any())).thenReturn(seat(1, USER_1));

        assertThatThrownBy(() -> roomService.action(USER_1, ROOM_ID, play(36)))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("管不上");
    }

    @Test
    void playFinishingHandSettlesWithSpringBonus()
    {
        // 1 号座位地主（36+底牌37），出 Q 后两家过，再出 37 出完 → 地主胜+春天（农民零出牌），倍数=3×2=6
        List<GameDdzMove> moves = new ArrayList<>(List.of(
                dealMove(Map.of(0, List.of(44), 1, List.of(36), 2, List.of(40)), List.of(37), 1),
                bidMove(1, 3, 2),
                playMove(1, List.of(36), 3),
                passMove(2, 4),
                passMove(0, 5)));
        GameDdzRoom room = room(DdzRoomStatus.PLAYING.name(), 1, 5);
        stubCommon(room, seats(1), moves);
        when(seatMapper.selectOne(any())).thenReturn(seat(1, USER_1));
        when(roomMapper.settleRoom(eq(ROOM_ID), eq(5), eq("LANDLORD_WIN"), eq(6), eq(1), any(), eq(7)))
                .thenReturn(1);

        DdzActionOutcome outcome = roomService.action(USER_1, ROOM_ID, play(37));

        assertThat(outcome.getOver()).isNotNull();
        assertThat(outcome.getOver().getResult()).isEqualTo("LANDLORD_WIN");
        assertThat(outcome.getOver().getSpring()).isTrue();
        assertThat(outcome.getOver().getMultiplier()).isEqualTo(6);
        verify(roomMapper).settleRoom(eq(ROOM_ID), eq(5), eq("LANDLORD_WIN"), eq(6), eq(1), any(), eq(7));
        verify(statService).recordOutcomes(eq("ddz"), any());
        verify(eventPublisher, atLeastOnce()).publishEvent(any(UserModifiedEvent.class));
        ArgumentCaptor<GameDdzSeat> saved = ArgumentCaptor.forClass(GameDdzSeat.class);
        verify(seatMapper, atLeastOnce()).updateById(saved.capture());
        assertThat(saved.getAllValues()).extracting(GameDdzSeat::getSeatNo, GameDdzSeat::getScore)
                .contains(tuple(0, -6), tuple(1, 12), tuple(2, -6));
    }

    @Test
    void repeatedNextRoundReturnsTheExistingRoom()
    {
        GameDdzRoom room = room(DdzRoomStatus.SETTLED.name(), null, 6);
        room.setMatchId(ROOM_ID);
        room.setMatchRounds(4);
        room.setMatchRound(1);
        List<GameDdzSeat> seats = seats(1);
        seats.forEach(seat -> seat.setRematch(1));
        stubCommon(room, seats, List.of());
        when(seatMapper.selectOne(any())).thenReturn(seats.get(0));
        when(roomMapper.selectNextRoundRoomId(ROOM_ID, 1)).thenReturn(77L);

        assertThat(roomService.rematch(USER_0, ROOM_ID).getNewRoomId()).isEqualTo(77L);
        verify(roomMapper, never()).insert(any(GameDdzRoom.class));
    }

    @Test
    void passRejectedWhenLeadingNewTrick()
    {
        GameDdzRoom room = room(DdzRoomStatus.PLAYING.name(), 0, 2);
        List<GameDdzMove> moves = List.of(
                dealMove(Map.of(0, List.of(44), 1, List.of(36), 2, List.of(40)), List.of(48), 1),
                bidMove(0, 3, 2));
        stubCommon(room, seats(0), moves);
        when(seatMapper.selectOne(any())).thenReturn(seat(0, USER_0));

        assertThatThrownBy(() -> roomService.action(USER_0, ROOM_ID, pass()))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不能过");
    }

    @Test
    void passAdvancesToNextSeat()
    {
        GameDdzRoom room = room(DdzRoomStatus.PLAYING.name(), 1, 3);
        stubCommon(room, seats(0), ledByLandlord());
        when(seatMapper.selectOne(any())).thenReturn(seat(1, USER_1));
        when(roomMapper.advanceAction(eq(ROOM_ID), eq("PLAYING"), eq(1), eq(3), eq(2), any(), eq(4)))
                .thenReturn(1);

        DdzActionOutcome outcome = roomService.action(USER_1, ROOM_ID, pass());
        assertThat(outcome).isNotNull();
        verify(roomMapper).advanceAction(eq(ROOM_ID), eq("PLAYING"), eq(1), eq(3), eq(2), any(), eq(4));
    }

    // ==================== 超时自动动作 ====================

    @Test
    void autoActPassesWhenNotLeading()
    {
        GameDdzRoom room = room(DdzRoomStatus.PLAYING.name(), 1, 3);
        room.setDeadline(LocalDateTime.now().minusSeconds(3));
        stubCommon(room, seats(0), ledByLandlord());
        when(seatMapper.selectOne(any())).thenReturn(seat(1, USER_1));
        when(roomMapper.advanceAction(eq(ROOM_ID), eq("PLAYING"), eq(1), eq(3), eq(2), any(), eq(4)))
                .thenReturn(1);

        DdzActionOutcome outcome = roomService.autoAct(ROOM_ID);
        assertThat(outcome).isNotNull();
        verify(roomMapper).advanceAction(eq(ROOM_ID), eq("PLAYING"), eq(1), eq(3), eq(2), any(), eq(4));
    }

    @Test
    void autoActIgnoresRoomWithFutureDeadline()
    {
        GameDdzRoom room = room(DdzRoomStatus.BIDDING.name(), 0, 1);
        room.setDeadline(LocalDateTime.now().plusSeconds(30));
        when(roomMapper.selectById(ROOM_ID)).thenReturn(room);

        assertThat(roomService.autoAct(ROOM_ID)).isNull();
        verify(moveMapper, never()).insert(any(GameDdzMove.class));
    }
}
