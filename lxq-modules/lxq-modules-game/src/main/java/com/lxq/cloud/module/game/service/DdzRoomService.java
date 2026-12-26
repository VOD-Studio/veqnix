package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.dto.DdzActionRequest;
import com.lxq.cloud.module.game.entity.GameDdzMove;
import com.lxq.cloud.module.game.entity.GameDdzRoom;
import com.lxq.cloud.module.game.entity.GameDdzRoomMessage;
import com.lxq.cloud.module.game.entity.GameDdzSeat;
import com.lxq.cloud.module.game.entity.GameInvite;
import com.lxq.cloud.module.game.entity.GameType;
import com.lxq.cloud.module.game.enums.DdzResult;
import com.lxq.cloud.module.game.enums.DdzRoomStatus;
import com.lxq.cloud.module.game.enums.GameInviteStatus;
import com.lxq.cloud.module.game.mapper.DdzInviteMapper;
import com.lxq.cloud.module.game.mapper.GameDdzMoveMapper;
import com.lxq.cloud.module.game.mapper.GameDdzRoomMapper;
import com.lxq.cloud.module.game.mapper.GameDdzRoomMessageMapper;
import com.lxq.cloud.module.game.mapper.GameDdzSeatMapper;
import com.lxq.cloud.module.game.mapper.GameInviteMapper;
import com.lxq.cloud.module.game.mapper.GameTypeMapper;
import com.lxq.cloud.module.game.rule.DdzCombo;
import com.lxq.cloud.module.game.rule.DdzRuleEngine;
import com.lxq.cloud.module.game.vo.DdzActionOutcome;
import com.lxq.cloud.module.game.vo.DdzHintVO;
import com.lxq.cloud.module.game.vo.DdzInviteVO;
import com.lxq.cloud.module.game.vo.DdzMoveVO;
import com.lxq.cloud.module.game.vo.DdzOverVO;
import com.lxq.cloud.module.game.vo.DdzRematchVO;
import com.lxq.cloud.module.game.vo.DdzRoomItemVO;
import com.lxq.cloud.module.game.vo.DdzRoomMessageVO;
import com.lxq.cloud.module.game.vo.DdzSeatVO;
import com.lxq.cloud.module.game.vo.DdzStateVO;
import com.lxq.cloud.module.game.vo.GameMatchVO;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.common.core.event.GameInviteEvent;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 斗地主房间服务（创建/入座/邀请/叫分/出牌/超时/结算/再来一局/详情/历史——多人牌局，
 * 独立于双人 GameRoomService；规则判定全部委托 DdzRuleEngine）。
 *
 * <p>服务端权威：座位归属、轮次、牌型合法性、倍数与胜负全在本服务判定。当前局面
 * （各家手牌/最后出牌/叫分进度）由 game_ddz_move 按序重放推导，不落列——单一事实来源。
 * 动作在房间条带锁内执行，配合条件 UPDATE（WHERE status/current_seat/move_count）构成
 * 并发双保险：超时定时器与用户动作竞争时只有一方 affected=1。
 *
 * <p>超时自动动作：叫分超时=不叫；跟牌超时=过牌；轮到首出超时=出最小单张（防死局）。
 *
 * <p>move_count 约定：一次动作路径内先插入全部 move 行，再以一次条件 UPDATE 把
 * move_count 推进到"该路径全部行数"（重发=BID+DEAL 两行、终局=PLAY+SETTLE 两行、其余一行）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DdzRoomService
{
    public static final String TYPE_CODE = "ddz";

    /** 单人同时参与的未结束斗地主房间上限（防刷房） */
    private static final int MAX_ACTIVE_ROOMS = 3;

    /** 邀请有效期（分钟） */
    private static final int INVITE_TTL_MINUTES = 5;

    /** 未开局房间的惰性过期时长（小时） */
    private static final int STALE_ROOM_HOURS = 24;

    /**
     * 全不叫重发上限轮次：第 3 轮（round_no ≥ 3）仍无人叫分则不再重发，
     * 随机指定地主并按叫 3 分处理（底倍数 3；同时兜底全挂机房间不会无限重发）。
     */
    private static final int FORCE_LANDLORD_ROUND = 3;

    private static final int MAX_PAGE_SIZE = 50;

    private final GameDdzRoomMapper roomMapper;

    private final GameDdzSeatMapper seatMapper;

    private final GameDdzMoveMapper moveMapper;

    private final DdzInviteMapper ddzInviteMapper;

    private final GameInviteMapper inviteMapper;

    private final GameDdzRoomMessageMapper messageMapper;

    private final GameTypeMapper typeMapper;

    private final GameUserStatService statService;

    private final GameRoomAccessService accessService;

    private final ObjectMapper objectMapper;

    private final ApplicationEventPublisher eventPublisher;

    /** 每步动作限时（秒）：叫分与出牌共用 */
    @Value("${game.ddz.action-timeout-seconds:30}")
    private int actionTimeoutSeconds;

    /** 房间条带锁（roomId 哈希取槽）：串行化同房间的入座/动作/超时，避免重放与竞态 */
    private final Object[] roomLocks = createLocks();

    private static Object[] createLocks()
    {
        Object[] locks = new Object[64];
        for (int i = 0; i < locks.length; i++)
        {
            locks[i] = new Object();
        }
        return locks;
    }

    private Object lockFor(Long roomId)
    {
        return roomLocks[(int) (Math.floorMod(roomId.hashCode(), roomLocks.length))];
    }

    // ==================== 重放推导 ====================

    /**
     * 重放推导的当前局面（仅当前发牌轮；hands 在地主确定后自动并入底牌）。
     */
    private static class ReplayState
    {
        int playerMode;

        Map<Integer, List<Integer>> hands = new TreeMap<>();

        List<Integer> bottom = new ArrayList<>();

        int landlordSeat = -1;

        int bidScore = 0;

        Map<Integer, Integer> bidScores = new HashMap<>();

        List<DdzStateVO.BidItem> bids = new ArrayList<>();

        boolean landlordDecided;

        /** 当前轮最后一手牌型（null=新一轮待首出） */
        DdzCombo lastCombo;

        int lastComboSeat = -1;

        Map<Integer, DdzStateVO.SeatAction> lastActionBySeat = new TreeMap<>();

        /** 连续过牌数（到 N-1 时新一轮开始，首出者=上一手出牌人） */
        int passCount;

        /** 实时倍数（地主定下后=叫分，每出一手炸弹/王炸 ×2） */
        int multiplier = 0;

        int bombTimes = 0;

        Map<Integer, Integer> playCounts = new HashMap<>();

        int bidsThisRound;

        ReplayState(int playerMode)
        {
            this.playerMode = playerMode;
        }
    }

    /** 重放房间动作序列推导局面（从最新 DEAL 行起；脏数据抛 ServiceException） */
    private ReplayState replay(GameDdzRoom room, List<GameDdzMove> moves)
    {
        int round = room.getRoundNo() == null ? 0 : room.getRoundNo();
        ReplayState state = new ReplayState(room.getPlayerMode());
        boolean inRound = false;
        for (GameDdzMove move : moves)
        {
            if (GameDdzMove.ACTION_DEAL.equals(move.getAction()))
            {
                boolean current = move.getRoundNo() != null && move.getRoundNo() == round;
                state = current ? parseDeal(move, room.getPlayerMode())
                        : new ReplayState(room.getPlayerMode());
                inRound = current;
                continue;
            }
            if (!inRound)
            {
                continue;
            }
            switch (move.getAction())
            {
                case GameDdzMove.ACTION_BID ->
                {
                    int seat = move.getSeatNo();
                    int score = move.getBidScore() == null ? 0 : move.getBidScore();
                    state.bidScores.put(seat, score);
                    state.bids.add(new DdzStateVO.BidItem(seat, score,
                            move.getAutoFlag() != null && move.getAutoFlag() == 1));
                    state.bidsThisRound++;
                    if (!state.landlordDecided
                            && (score == 3 || state.bidsThisRound == state.playerMode))
                    {
                        decideLandlord(state);
                    }
                }
                case GameDdzMove.ACTION_PLAY ->
                {
                    List<Integer> cards = readCards(move.getCardsJson());
                    int seat = move.getSeatNo();
                    List<Integer> hand = state.hands.get(seat);
                    if (hand == null)
                    {
                        continue;
                    }
                    hand.removeAll(cards);
                    DdzCombo combo = DdzRuleEngine.parse(cards, state.playerMode);
                    state.lastCombo = combo;
                    state.lastComboSeat = seat;
                    state.passCount = 0;
                    state.lastActionBySeat.put(seat, new DdzStateVO.SeatAction(seat, false, cards,
                            combo.type().name()));
                    state.playCounts.merge(seat, 1, Integer::sum);
                    if (combo.type().isBombFamily())
                    {
                        state.multiplier *= 2;
                        state.bombTimes++;
                    }
                }
                case GameDdzMove.ACTION_PASS ->
                {
                    int seat = move.getSeatNo();
                    state.lastActionBySeat.put(seat, new DdzStateVO.SeatAction(seat, true, List.of(), null));
                    state.passCount++;
                    if (state.passCount >= state.playerMode - 1)
                    {
                        state.lastCombo = null;
                        state.passCount = 0;
                    }
                }
                default ->
                {
                }
            }
        }
        return state;
    }

    private ReplayState parseDeal(GameDdzMove dealMove, int playerMode)
    {
        ReplayState state = new ReplayState(playerMode);
        try
        {
            JsonNode root = objectMapper.readTree(dealMove.getCardsJson());
            JsonNode hands = root.path("hands");
            for (int seat = 0; seat < playerMode; seat++)
            {
                List<Integer> cards = new ArrayList<>();
                JsonNode seatCards = hands.path(String.valueOf(seat));
                if (seatCards.isArray())
                {
                    seatCards.forEach(card -> cards.add(card.asInt()));
                }
                DdzRuleEngine.sortHand(cards);
                state.hands.put(seat, cards);
            }
            JsonNode bottom = root.path("bottom");
            if (bottom.isArray())
            {
                bottom.forEach(card -> state.bottom.add(card.asInt()));
            }
        }
        catch (Exception exception)
        {
            throw new ServiceException("发牌数据解析失败，请联系管理员核查房间 " + dealMove.getRoomId());
        }
        return state;
    }

    /** 叫分轮结束：最高叫分者为地主（分数严格递增，最高分唯一），底牌并入其手牌 */
    private void decideLandlord(ReplayState state)
    {
        int bestSeat = -1;
        int bestScore = 0;
        for (Map.Entry<Integer, Integer> entry : state.bidScores.entrySet())
        {
            if (entry.getValue() > bestScore)
            {
                bestScore = entry.getValue();
                bestSeat = entry.getKey();
            }
        }
        if (bestSeat < 0)
        {
            return;
        }
        state.landlordDecided = true;
        state.landlordSeat = bestSeat;
        state.bidScore = bestScore;
        state.multiplier = bestScore;
        List<Integer> landlordHand = state.hands.get(bestSeat);
        landlordHand.addAll(state.bottom);
        DdzRuleEngine.sortHand(landlordHand);
    }

    private List<Integer> readCards(String cardsJson)
    {
        try
        {
            List<Integer> cards = new ArrayList<>();
            JsonNode node = objectMapper.readTree(cardsJson);
            if (node.isArray())
            {
                node.forEach(card -> cards.add(card.asInt()));
            }
            return cards;
        }
        catch (Exception exception)
        {
            throw new ServiceException("出牌数据解析失败");
        }
    }

    // ==================== 房间生命周期 ====================

    /** 创建房间（WAITING；创建者即 0 号座位；大厅展示直至满员自动开局） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzActionOutcome createRoom(Long userId, Integer playerMode, String accessMode, Integer rounds)
    {
        requireLogin(userId);
        if (playerMode == null || (playerMode != 3 && playerMode != 4))
        {
            throw new ServiceException("人数模式只支持 3 人或 4 人");
        }
        Integer matchRounds = GameMatchRounds.normalize(rounds);
        requireTypeEnabled();
        if (roomMapper.countActiveByUser(userId) >= MAX_ACTIVE_ROOMS)
        {
            throw new ServiceException("你参与的未结束斗地主房间已达上限（" + MAX_ACTIVE_ROOMS + " 个）");
        }
        GameDdzRoom room = new GameDdzRoom();
        room.setRoomNo(generateRoomNo());
        room.setGameType(TYPE_CODE);
        room.setPlayerMode(playerMode);
        room.setOwnerId(userId);
        room.setAccessMode(GameRoomAccessService.normalize(accessMode));
        room.setStatus(DdzRoomStatus.WAITING.name());
        room.setRoundNo(0);
        room.setMoveCount(0);
        room.setSpringFlag(0);
        if (roomMapper.insert(room) != 1)
        {
            throw new ServiceException("创建房间失败，请稍后重试");
        }
        beginMatch(room, matchRounds);
        insertSeat(room.getId(), 0, userId);
        return buildOutcome(room.getId(), "created", userId, null);
    }

    /** 将机器人代开的房间清空，首个入座者接管房主。 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public void convertToBotOpenRoom(Long roomId)
    {
        GameDdzRoom room = requireRoom(roomId);
        if (!DdzRoomStatus.WAITING.name().equals(room.getStatus())) throw new ServiceException("房间当前不可转换");
        seatMapper.delete(new LambdaQueryWrapper<GameDdzSeat>().eq(GameDdzSeat::getRoomId, roomId));
        room.setOwnerId(-2L);
        roomMapper.updateById(room);
    }

    public void expireBotOpenRooms(LocalDateTime cutoff)
    {
        roomMapper.selectList(new LambdaQueryWrapper<GameDdzRoom>().eq(GameDdzRoom::getOwnerId, -2L)
                .eq(GameDdzRoom::getStatus, DdzRoomStatus.WAITING.name()).lt(GameDdzRoom::getCreateTime, cutoff))
                .forEach(room -> { room.setStatus(DdzRoomStatus.EXPIRED.name()); roomMapper.updateById(room); });
    }

    /** 按房间号加入（WAITING 且未满员） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzActionOutcome joinByNo(Long userId, String roomNo)
    {
        requireLogin(userId);
        if (roomNo == null || roomNo.isBlank())
        {
            throw new ServiceException("请输入房间号");
        }
        GameDdzRoom room = roomMapper.selectOne(new LambdaQueryWrapper<GameDdzRoom>()
                .eq(GameDdzRoom::getRoomNo, roomNo.strip().toUpperCase()));
        if (room == null)
        {
            throw new ServiceException("房间不存在，请核对房间号");
        }
        synchronized (lockFor(room.getId()))
        {
            room = requireRoom(room.getId());
            if (Objects.equals(room.getOwnerId(), -2L)) { room.setOwnerId(userId); roomMapper.updateById(room); }
            accessService.requireAllowed(room.getAccessMode(), room.getOwnerId(), userId, true);
            seatIn(userId, room, "加入");
            boolean started = !DdzRoomStatus.WAITING.name().equals(room.getStatus());
            return buildOutcome(room.getId(), started ? "started" : "joined", userId, null);
        }
    }

    /** 大厅直接加入（WAITING 且未满员；入座即满自动发牌开局） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzActionOutcome joinRoom(Long userId, Long roomId)
    {
        return joinRoom(userId, roomId, false);
    }

    /** 通过群聊游戏卡片加入时视为持有房间链接，跳过好友/房号模式限制。 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzActionOutcome joinRoom(Long userId, Long roomId, boolean viaLink)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameDdzRoom room = requireRoom(roomId);
            if (Objects.equals(room.getOwnerId(), -2L)) { room.setOwnerId(userId); roomMapper.updateById(room); }
            if (!viaLink) accessService.requireAllowed(room.getAccessMode(), room.getOwnerId(), userId, false);
            seatIn(userId, room, "加入");
            boolean started = !DdzRoomStatus.WAITING.name().equals(room.getStatus());
            return buildOutcome(roomId, started ? "started" : "joined", userId, null);
        }
    }

    /**
     * 退出房间：WAITING 成员退出=释放座位（房主退出=解散房间）；
     * BIDDING 任何成员退出=整房流局（ABORTED 不计战绩）；PLAYING 请走认输。
     */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzActionOutcome leaveRoom(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameDdzRoom room = requireRoom(roomId);
            requireMySeat(roomId, userId);
            if (DdzRoomStatus.WAITING.name().equals(room.getStatus()))
            {
                if (Objects.equals(room.getOwnerId(), userId))
                {
                    return cancelInternal(room, userId);
                }
                GameDdzSeat seat = requireMySeat(roomId, userId);
                seatMapper.deleteById(seat.getId());
                return buildOutcome(roomId, "left", userId, null);
            }
            if (DdzRoomStatus.BIDDING.name().equals(room.getStatus()))
            {
                cancelPendingInvites(room.getId());
                if (roomMapper.abortFromBidding(room.getId(), LocalDateTime.now()) != 1)
                {
                    throw new ServiceException("房间状态已变化，请刷新");
                }
                room.setStatus(DdzRoomStatus.ABORTED.name());
                publishRoomEvents(room, userId, "斗地主房间 " + room.getRoomNo() + " 因成员退出已流局");
                return buildOutcome(room.getId(), "aborted", userId, null);
            }
            throw new ServiceException("对局进行中，请使用认输结束对局");
        }
    }

    /** 房主取消未开局房间（关联待响应邀请一并取消） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzActionOutcome cancelRoom(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameDdzRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以取消房间");
            }
            if (!DdzRoomStatus.isCancellable(room.getStatus()))
            {
                throw new ServiceException("对局已开始或已结束，无法取消");
            }
            return cancelInternal(room, userId);
        }
    }

    private DdzActionOutcome cancelInternal(GameDdzRoom room, Long actorId)
    {
        cancelPendingInvites(room.getId());
        room.setStatus(DdzRoomStatus.CANCELED.name());
        roomMapper.updateById(room);
        publishRoomEvents(room, actorId, "房主解散了斗地主房间 " + room.getRoomNo());
        return buildOutcome(room.getId(), "canceled", actorId, null);
    }

    // ==================== 邀请（复用 game_invite，一间房可并存多个 PENDING） ====================

    /** 邀请好友入座（房主在房间未满员时可发；同一受邀人同房间同时仅一个待响应） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzInviteVO invite(Long userId, Long roomId, Long inviteeId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireValidId(inviteeId, "受邀用户ID不合法");
        synchronized (lockFor(roomId))
        {
            GameDdzRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以发送邀请");
            }
            if (!DdzRoomStatus.WAITING.name().equals(room.getStatus()))
            {
                throw new ServiceException("房间已开局或已结束，无法邀请");
            }
            if (Objects.equals(inviteeId, userId))
            {
                throw new ServiceException("不能邀请自己");
            }
            if (ddzInviteMapper.selectAvailableUserId(inviteeId) == null)
            {
                throw new ServiceException("受邀用户不存在或不可用");
            }
            if (seatMapper.selectOne(seatQuery(roomId, inviteeId)) != null)
            {
                throw new ServiceException("对方已在房间内");
            }
            inviteMapper.expireStaleInvites();
            if (ddzInviteMapper.selectPendingId(roomId, inviteeId) != null)
            {
                throw new ServiceException("已向该用户发出邀请，请等待对方响应");
            }
            GameInvite invite = new GameInvite();
            invite.setRoomId(roomId);
            invite.setGameType(TYPE_CODE);
            invite.setInviterId(userId);
            invite.setInviteeId(inviteeId);
            invite.setStatus(GameInviteStatus.PENDING.name());
            invite.setExpireTime(LocalDateTime.now().plusMinutes(INVITE_TTL_MINUTES));
            if (ddzInviteMapper.insert(invite) != 1)
            {
                throw new ServiceException("发送邀请失败，请稍后重试");
            }
            // 铃铛（ddz-invite 域，relatedId=inviteId → 前端跳斗地主大厅 ?invite= 处理）+ im 卡片
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, inviteeId,
                    UserModifiedEvent.DOMAIN_DDZ_INVITE, invite.getId(),
                    "邀请你加入斗地主房间 " + room.getRoomNo() + "（" + room.getPlayerMode() + " 人局）"));
            eventPublisher.publishEvent(new GameInviteEvent(invite.getId(), roomId, room.getRoomNo(),
                    TYPE_CODE, typeName(), userId, inviteeId, GameInviteEvent.STATUS_PENDING));
            DdzInviteVO fresh = ddzInviteMapper.selectDdzPendingByInvitee(inviteeId).stream()
                    .filter(item -> Objects.equals(item.getId(), invite.getId()))
                    .findFirst().orElse(null);
            return fillInvite(fresh);
        }
    }

    /** 我的待响应斗地主邀请（过期惰性关闭） */
    public List<DdzInviteVO> pendingInvites(Long userId)
    {
        requireLogin(userId);
        inviteMapper.expireStaleInvites();
        expireStale();
        return ddzInviteMapper.selectDdzPendingByInvitee(userId).stream().map(this::fillInvite).toList();
    }

    /** 接受邀请=入座（满员即自动发牌开局；房间已开局/已满则邀请失效） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzActionOutcome acceptInvite(Long userId, Long inviteId)
    {
        requireLogin(userId);
        requireValidId(inviteId, "邀请ID不合法");
        inviteMapper.expireStaleInvites();
        GameInvite invite = ddzInviteMapper.selectById(inviteId);
        if (invite == null || !Objects.equals(invite.getInviteeId(), userId)
                || !TYPE_CODE.equals(invite.getGameType()))
        {
            throw new ServiceException("邀请不存在");
        }
        if (!GameInviteStatus.PENDING.name().equals(invite.getStatus()))
        {
            throw new ServiceException("邀请已被处理或已过期");
        }
        Long roomId = invite.getRoomId();
        synchronized (lockFor(roomId))
        {
            GameDdzRoom room = requireRoom(roomId);
            if (!DdzRoomStatus.WAITING.name().equals(room.getStatus()))
            {
                invite.setStatus(GameInviteStatus.EXPIRED.name());
                ddzInviteMapper.updateById(invite);
                throw new ServiceException("房间已开局，邀请失效");
            }
            try
            {
                seatIn(userId, room, "接受邀请");
            }
            catch (ServiceException exception)
            {
                invite.setStatus(GameInviteStatus.EXPIRED.name());
                ddzInviteMapper.updateById(invite);
                throw exception;
            }
            invite.setStatus(GameInviteStatus.ACCEPTED.name());
            ddzInviteMapper.updateById(invite);
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, invite.getInviterId(),
                    UserModifiedEvent.DOMAIN_DDZ, roomId,
                    "接受了你的斗地主邀请（房间 " + room.getRoomNo() + "）"));
            eventPublisher.publishEvent(new GameInviteEvent(inviteId, roomId, room.getRoomNo(),
                    TYPE_CODE, typeName(), invite.getInviterId(), userId, GameInviteEvent.STATUS_ACCEPTED));
            boolean started = !DdzRoomStatus.WAITING.name().equals(room.getStatus());
            DdzActionOutcome outcome = buildOutcome(roomId, started ? "started" : "accepted", userId, null);
            outcome.setNotifyUserId(invite.getInviterId());
            return outcome;
        }
    }

    /** 拒绝邀请（房间保持 WAITING，房主可继续邀请他人） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public void rejectInvite(Long userId, Long inviteId)
    {
        requireLogin(userId);
        requireValidId(inviteId, "邀请ID不合法");
        GameInvite invite = ddzInviteMapper.selectById(inviteId);
        if (invite == null || !Objects.equals(invite.getInviteeId(), userId)
                || !TYPE_CODE.equals(invite.getGameType()))
        {
            throw new ServiceException("邀请不存在");
        }
        if (!GameInviteStatus.PENDING.name().equals(invite.getStatus()))
        {
            throw new ServiceException("邀请已被处理或已过期");
        }
        invite.setStatus(GameInviteStatus.REJECTED.name());
        ddzInviteMapper.updateById(invite);
        GameDdzRoom room = roomMapper.selectById(invite.getRoomId());
        if (room != null)
        {
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, invite.getInviterId(),
                    UserModifiedEvent.DOMAIN_DDZ, room.getId(), "拒绝了你的斗地主邀请"));
            eventPublisher.publishEvent(new GameInviteEvent(inviteId, room.getId(), room.getRoomNo(),
                    TYPE_CODE, typeName(), invite.getInviterId(), userId, GameInviteEvent.STATUS_REJECTED));
        }
    }

    // ==================== 对局动作（WS 主通道 / REST 备用 / 超时自动 三入口共用） ====================

    /** 动作统一入口：bid=叫分 play=出牌 pass=过牌 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzActionOutcome action(Long userId, Long roomId, DdzActionRequest request)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        if (request == null || request.getAction() == null || request.getAction().isBlank())
        {
            throw new ServiceException("缺少动作类型");
        }
        synchronized (lockFor(roomId))
        {
            GameDdzRoom room = requireRoom(roomId);
            GameDdzSeat seat = requireMySeat(roomId, userId);
            return switch (request.getAction())
            {
                case "bid" -> bid(room, seat, request.getBidScore() == null ? -1 : request.getBidScore(), false);
                case "play" ->
                {
                    if (request.getCards() == null || request.getCards().isEmpty())
                    {
                        throw new ServiceException("请选择要出的牌");
                    }
                    yield play(room, seat, request.getCards(), false);
                }
                case "pass" -> pass(room, seat, false);
                default -> throw new ServiceException("不支持的动作类型");
            };
        }
    }

    /** 超时自动动作（定时器触发；房间状态/deadline 复核后执行，无需用户在线） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzActionOutcome autoAct(Long roomId)
    {
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameDdzRoom room = roomMapper.selectById(roomId);
            if (room == null || !DdzRoomStatus.isRunning(room.getStatus()) || room.getDeadline() == null
                    || room.getCurrentSeat() == null || room.getDeadline().isAfter(LocalDateTime.now()))
            {
                return null;
            }
            GameDdzSeat seat = seatMapper.selectOne(seatQuery(roomId, null)
                    .eq(GameDdzSeat::getSeatNo, room.getCurrentSeat()));
            if (seat == null)
            {
                return null;
            }
            if (DdzRoomStatus.BIDDING.name().equals(room.getStatus()))
            {
                return bid(room, seat, 0, true);
            }
            ReplayState state = replay(room, moveMapper.selectByRoomAsc(roomId));
            if (state.lastCombo == null)
            {
                // 首出超时：出最小单张防死局
                List<Integer> hand = state.hands.get(seat.getSeatNo());
                if (hand == null || hand.isEmpty())
                {
                    return null;
                }
                return play(room, seat, List.of(hand.get(0)), true);
            }
            return pass(room, seat, true);
        }
    }

    /** 出牌提示（我的回合才可调；mustPass=true 表示要不起） */
    public DdzHintVO hint(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        GameDdzRoom room = requireRoom(roomId);
        GameDdzSeat seat = requireMySeat(roomId, userId);
        if (!DdzRoomStatus.PLAYING.name().equals(room.getStatus())
                || !Objects.equals(room.getCurrentSeat(), seat.getSeatNo()))
        {
            throw new ServiceException("还没轮到你出牌");
        }
        ReplayState state = replay(room, moveMapper.selectByRoomAsc(roomId));
        List<Integer> hand = state.hands.get(seat.getSeatNo());
        List<Integer> cards = DdzRuleEngine.hint(hand, state.lastCombo);
        DdzHintVO vo = new DdzHintVO();
        vo.setMustPass(cards == null);
        vo.setCards(cards);
        return vo;
    }

    /** 认输（立即结算认输方负：地主认输=农民胜；农民认输=地主胜；按当前倍数计、不计春天） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzActionOutcome resign(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameDdzRoom room = requireRoom(roomId);
            GameDdzSeat seat = requireMySeat(roomId, userId);
            if (!DdzRoomStatus.PLAYING.name().equals(room.getStatus()))
            {
                throw new ServiceException("对局未在出牌阶段，无需认输");
            }
            ReplayState state = replay(room, moveMapper.selectByRoomAsc(roomId));
            boolean landlordResign = seat.getSeatNo() != null && seat.getSeatNo() == state.landlordSeat;
            int winnerSide = landlordResign ? GameDdzSeat.ROLE_FARMER : GameDdzSeat.ROLE_LANDLORD;
            // 认输：仅 SETTLE 一行
            return settle(room, state, winnerSide, false, "RESIGN", userId, room.getMoveCount() + 1);
        }
    }

    /** 再来一局或下一局：全员确认后自动建新房（同人数/座次/房主），直接发牌进叫分 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzRematchVO rematch(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameDdzRoom room = requireRoom(roomId);
            if (!DdzRoomStatus.SETTLED.name().equals(room.getStatus()))
            {
                throw new ServiceException("对局尚未结束");
            }
            GameDdzSeat mine = requireMySeat(roomId, userId);
            mine.setRematch(1);
            seatMapper.updateById(mine);
            List<GameDdzSeat> seats = listSeatEntities(roomId);
            DdzRematchVO vo = new DdzRematchVO();
            vo.setRoomId(roomId);
            vo.setAllSeats(seats.stream().map(GameDdzSeat::getSeatNo).toList());
            vo.setConfirmedSeats(seats.stream()
                    .filter(item -> item.getRematch() != null && item.getRematch() == 1)
                    .map(GameDdzSeat::getSeatNo).toList());
            if (GameMatchRounds.hasNext(room.getMatchId(), room.getMatchRounds(), room.getMatchRound()))
            {
                // 下一局已经开始时（重复点击、断线重连）直接给出房间
                Long nextRoomId = roomMapper.selectNextRoundRoomId(room.getMatchId(), room.getMatchRound());
                if (nextRoomId != null)
                {
                    vo.setNewRoomId(nextRoomId);
                    return vo;
                }
            }
            boolean allConfirmed = seats.stream()
                    .allMatch(item -> item.getRematch() != null && item.getRematch() == 1);
            if (allConfirmed)
            {
                GameDdzRoom newRoom = new GameDdzRoom();
                newRoom.setRoomNo(generateRoomNo());
                newRoom.setGameType(TYPE_CODE);
                newRoom.setPlayerMode(room.getPlayerMode());
                newRoom.setOwnerId(room.getOwnerId());
                newRoom.setAccessMode(room.getAccessMode());
                newRoom.setStatus(DdzRoomStatus.WAITING.name());
                newRoom.setRoundNo(0);
                newRoom.setMoveCount(0);
                newRoom.setSpringFlag(0);
                boolean nextRound = GameMatchRounds.hasNext(room.getMatchId(), room.getMatchRounds(),
                        room.getMatchRound());
                if (nextRound)
                {
                    newRoom.setMatchId(room.getMatchId());
                    newRoom.setMatchRounds(room.getMatchRounds());
                    newRoom.setMatchRound(room.getMatchRound() + 1);
                }
                if (roomMapper.insert(newRoom) != 1)
                {
                    throw new ServiceException("创建新对局失败，请稍后重试");
                }
                if (!nextRound)
                {
                    // 约定的局数已打完，按同样的局数重新开始
                    beginMatch(newRoom, room.getMatchRounds());
                }
                for (GameDdzSeat seat : seats)
                {
                    insertSeat(newRoom.getId(), seat.getSeatNo(), seat.getUserId());
                }
                GameDdzRoom fresh = roomMapper.selectById(newRoom.getId());
                dealAndStartBidding(fresh, fresh.getPlayerMode(), fresh.getMoveCount() + 1);
                vo.setNewRoomId(newRoom.getId());
            }
            return vo;
        }
    }

    // ==================== 对局内聊天 ====================

    /** 房间消息分页（旧→新阅读顺序） */
    public GamePageResult<DdzRoomMessageVO> listRoomMessages(Long userId, Long roomId, long pageNum, long pageSize)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireMember(roomId, userId);
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<DdzRoomMessageVO> page = messageMapper.selectRoomPage(new Page<>(safePageNum, safePageSize), roomId);
        List<DdzRoomMessageVO> records = new ArrayList<>(page.getRecords());
        java.util.Collections.reverse(records);
        return new GamePageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 发送对局内消息（入座成员可发；推送由入口层触发） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public DdzRoomMessageVO sendRoomMessage(Long userId, Long roomId, String content)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireMember(roomId, userId);
        String text = content == null ? "" : content.strip();
        if (text.isEmpty())
        {
            throw new ServiceException("消息内容不能为空");
        }
        if (text.length() > 500)
        {
            throw new ServiceException("消息内容不能超过500个字符");
        }
        GameDdzRoomMessage message = new GameDdzRoomMessage();
        message.setRoomId(roomId);
        message.setSenderId(userId);
        message.setContent(text);
        if (messageMapper.insert(message) != 1)
        {
            throw new ServiceException("消息发送失败，请稍后重试");
        }
        return messageMapper.selectRoomPage(new Page<>(1, 50), roomId).getRecords().stream()
                .filter(item -> Objects.equals(item.getId(), message.getId()))
                .findFirst()
                .orElseThrow(() -> new ServiceException("消息发送失败，请稍后重试"));
    }

    // ==================== 查询（详情/动作记录/大厅/历史） ====================

    /** 房间详情=我的视角全量快照（断线重连恢复入口；仅入座成员可见） */
    public DdzStateVO detail(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        GameDdzSeat seat = requireMember(roomId, userId);
        GameDdzRoom room = requireRoom(roomId);
        Map<Long, DdzStateVO> states = buildStates(room, seatMapper.selectSeatsWithUser(roomId),
                moveMapper.selectByRoomAsc(roomId));
        return states.get(seat.getUserId());
    }

    /** 房间动作记录（回放时间线；进行中房间 DEAL 只给本人手牌，结算后全员亮牌） */
    public List<DdzMoveVO> roomMoves(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        GameDdzSeat seat = requireMember(roomId, userId);
        GameDdzRoom room = requireRoom(roomId);
        boolean settled = DdzRoomStatus.SETTLED.name().equals(room.getStatus());
        Map<Integer, String> seatNames = new HashMap<>();
        seatMapper.selectSeatsWithUser(roomId)
                .forEach(item -> seatNames.put(item.getSeatNo(), item.getNickName()));
        List<DdzMoveVO> result = new ArrayList<>();
        for (GameDdzMove move : moveMapper.selectByRoomAsc(roomId))
        {
            DdzMoveVO vo = DdzMoveVO.from(move);
            vo.setNickName(seatNames.get(move.getSeatNo()));
            if (GameDdzMove.ACTION_DEAL.equals(move.getAction()))
            {
                if (settled)
                {
                    vo.setDealHands(parseDealHands(move, room.getPlayerMode()));
                }
                else
                {
                    vo.setCards(parseDealHands(move, room.getPlayerMode())
                            .getOrDefault(seat.getSeatNo(), List.of()));
                }
            }
            else if (GameDdzMove.ACTION_PLAY.equals(move.getAction()))
            {
                vo.setCards(readCards(move.getCardsJson()));
            }
            result.add(vo);
        }
        return result;
    }

    /** 大厅开放房间（WAITING 未满员，可点击直接入座） */
    public List<DdzRoomItemVO> openRooms(Long userId)
    {
        requireLogin(userId);
        expireStale();
        List<DdzRoomItemVO> rooms = roomMapper.selectOpenRooms(userId);
        fillSeats(rooms);
        rooms.forEach(room -> room.setMySeat(seatOf(room.getSeats(), userId)));
        return rooms;
    }

    /** 我参与的未结束房间（大厅"进行中"） */
    public List<DdzRoomItemVO> myActiveRooms(Long userId)
    {
        requireLogin(userId);
        expireStale();
        List<DdzRoomItemVO> rooms = roomMapper.selectActiveByUser(userId);
        fillSeats(rooms);
        fillMyFlags(rooms, userId);
        return rooms;
    }

    /** 我的历史对局（已结算，分页） */
    public GamePageResult<DdzRoomItemVO> myHistory(Long userId, long pageNum, long pageSize)
    {
        requireLogin(userId);
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<DdzRoomItemVO> page = roomMapper.selectHistoryPage(new Page<>(safePageNum, safePageSize), userId);
        List<DdzRoomItemVO> rooms = new ArrayList<>(page.getRecords());
        fillSeats(rooms);
        fillMyFlags(rooms, userId);
        return new GamePageResult<>(rooms, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 服务器重启恢复：进行中房间清单（实时层重挂超时定时器） */
    public List<GameDdzRoom> findRunningRooms()
    {
        return roomMapper.selectRunningRooms();
    }

    /** 全员视角快照（再来一局建新房等场景的独立推送入口） */
    public Map<Long, DdzStateVO> statesForRoom(Long roomId)
    {
        GameDdzRoom room = requireRoom(roomId);
        List<DdzSeatVO> seats = seatMapper.selectSeatsWithUser(roomId);
        seats.forEach(seat -> seat.setOwner(Objects.equals(seat.getUserId(), room.getOwnerId())));
        return buildStates(room, seats, moveMapper.selectByRoomAsc(roomId));
    }

    public GameDdzRoom findRoom(Long roomId)
    {
        if (roomId == null || roomId <= 0)
        {
            return null;
        }
        return roomMapper.selectById(roomId);
    }

    /** 房间成员清单（推送目标快照） */
    public List<DdzSeatVO> roomMembers(Long roomId)
    {
        return seatMapper.selectSeatsWithUser(roomId);
    }

    // ==================== 动作内部实现（锁与事务内） ====================

    private DdzActionOutcome bid(GameDdzRoom room, GameDdzSeat seat, int score, boolean auto)
    {
        if (!DdzRoomStatus.BIDDING.name().equals(room.getStatus()))
        {
            throw new ServiceException("当前不在叫分阶段");
        }
        if (!Objects.equals(room.getCurrentSeat(), seat.getSeatNo()))
        {
            throw new ServiceException("还没轮到你叫分");
        }
        if (score < 0 || score > 3)
        {
            throw new ServiceException("叫分只能是不叫/1/2/3 分");
        }
        ReplayState state = replay(room, moveMapper.selectByRoomAsc(room.getId()));
        int currentHighest = state.bidScores.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        if (score > 0 && score <= currentHighest)
        {
            throw new ServiceException("叫分必须高于前一家（当前最高 " + currentHighest + " 分）");
        }
        int moveNo = room.getMoveCount() + 1;
        insertMove(room, seat, GameDdzMove.ACTION_BID, moveNo, score, null, null, null, null, auto);
        seat.setBidScore(score);
        seatMapper.updateById(seat);

        if (score == 3)
        {
            // 叫 3 立即成地主
            return toPlaying(room, seat.getSeatNo(), 3, moveNo, seat.getUserId());
        }
        if (state.bidsThisRound + 1 >= room.getPlayerMode())
        {
            // 全员叫完：最高者地主（分数严格递增，最高分唯一）；全不叫 → 前两轮重发，第 3 轮随机指定地主按 3 分
            if (score == 0 && currentHighest == 0)
            {
                int round = room.getRoundNo() == null ? 1 : room.getRoundNo();
                if (round >= FORCE_LANDLORD_ROUND)
                {
                    return forceRandomLandlord(room, seat, moveNo);
                }
                dealAndStartBidding(room, room.getPlayerMode(), room.getMoveCount() + 2);
                return buildOutcome(room.getId(), "redealt", seat.getUserId(), room.getDeadline());
            }
            int landlordSeat = score > currentHighest ? seat.getSeatNo() : highestBidSeat(state);
            return toPlaying(room, landlordSeat, Math.max(score, currentHighest), moveNo, seat.getUserId());
        }
        int nextSeat = (seat.getSeatNo() + 1) % room.getPlayerMode();
        LocalDateTime deadline = nextDeadline();
        if (roomMapper.advanceAction(room.getId(), DdzRoomStatus.BIDDING.name(), seat.getSeatNo(),
                room.getMoveCount(), nextSeat, deadline, moveNo) != 1)
        {
            throw new ServiceException("叫分失败，请刷新后重试");
        }
        return buildOutcome(room.getId(), null, seat.getUserId(), deadline);
    }

    /** 已叫分中的最高分座位（调用前提：存在 >0 的叫分） */
    private int highestBidSeat(ReplayState state)
    {
        int bestSeat = -1;
        int bestScore = 0;
        for (Map.Entry<Integer, Integer> entry : state.bidScores.entrySet())
        {
            if (entry.getValue() > bestScore)
            {
                bestScore = entry.getValue();
                bestSeat = entry.getKey();
            }
        }
        return bestSeat;
    }

    /**
     * 第 3 轮仍无人叫分：随机指定地主并按叫 3 分处理。
     * 追加一条 BID(3, auto=1) 日志（lastBidNo+1），重放按"叫 3 即地主"自然推导——
     * 牌局/历史/审计无需感知强制指定的特殊性；随机后天然开局出牌。
     */
    private DdzActionOutcome forceRandomLandlord(GameDdzRoom room, GameDdzSeat lastBidder, int lastBidNo)
    {
        int landlordSeat = ThreadLocalRandom.current().nextInt(room.getPlayerMode());
        GameDdzSeat landlord = listSeatEntities(room.getId()).stream()
                .filter(item -> item.getSeatNo() != null && item.getSeatNo() == landlordSeat)
                .findFirst().orElse(lastBidder);
        int forcedBidNo = lastBidNo + 1;
        insertMove(room, landlord, GameDdzMove.ACTION_BID, forcedBidNo, 3, null, null, null, null, true);
        landlord.setBidScore(3);
        seatMapper.updateById(landlord);
        return toPlaying(room, landlordSeat, 3, forcedBidNo, lastBidder.getUserId());
    }

    private DdzActionOutcome toPlaying(GameDdzRoom room, int landlordSeat, int bidScore, int currentMoveNo,
            Long actorId)
    {
        LocalDateTime deadline = nextDeadline();
        if (roomMapper.startPlaying(room.getId(), room.getCurrentSeat(), room.getMoveCount(),
                landlordSeat, bidScore, deadline, currentMoveNo) != 1)
        {
            throw new ServiceException("开局失败，房间状态已变化，请刷新");
        }
        // 座位角色落库：地主 1 / 农民 2（各家叫分保留在座位行）
        for (GameDdzSeat seat : listSeatEntities(room.getId()))
        {
            seat.setRole(seat.getSeatNo() != null && seat.getSeatNo() == landlordSeat
                    ? GameDdzSeat.ROLE_LANDLORD : GameDdzSeat.ROLE_FARMER);
            seatMapper.updateById(seat);
        }
        room.setStatus(DdzRoomStatus.PLAYING.name());
        room.setLandlordSeat(landlordSeat);
        room.setBidScore(bidScore);
        room.setCurrentSeat(landlordSeat);
        room.setDeadline(deadline);
        room.setMoveCount(currentMoveNo);
        return buildOutcome(room.getId(), "started", actorId, deadline);
    }

    private DdzActionOutcome play(GameDdzRoom room, GameDdzSeat seat, List<Integer> cards, boolean auto)
    {
        if (!DdzRoomStatus.PLAYING.name().equals(room.getStatus()))
        {
            throw new ServiceException("当前不在出牌阶段");
        }
        if (!Objects.equals(room.getCurrentSeat(), seat.getSeatNo()))
        {
            throw new ServiceException("还没轮到你出牌");
        }
        ReplayState state = replay(room, moveMapper.selectByRoomAsc(room.getId()));
        List<Integer> hand = state.hands.get(seat.getSeatNo());
        if (hand == null)
        {
            throw new ServiceException("手牌数据异常，请联系管理员");
        }
        // 所选牌必须恰为手牌子集（多重集精确匹配）
        List<Integer> remaining = new ArrayList<>(hand);
        for (int card : cards)
        {
            if (!remaining.remove((Integer) card))
            {
                throw new ServiceException("所选牌不在你的手牌中");
            }
        }
        DdzCombo combo = DdzRuleEngine.parse(cards, room.getPlayerMode());
        if (state.lastCombo != null && !DdzRuleEngine.beats(combo, state.lastCombo))
        {
            throw new ServiceException("管不上上家的「" + state.lastCombo.type().label() + "」");
        }
        List<Integer> sorted = new ArrayList<>(cards);
        DdzRuleEngine.sortHand(sorted);
        int newMultiplier = state.multiplier * (combo.type().isBombFamily() ? 2 : 1);
        int moveNo = room.getMoveCount() + 1;
        insertMove(room, seat, GameDdzMove.ACTION_PLAY, moveNo, null, writeValue(sorted),
                combo.type().name(), combo.mainRank(), newMultiplier, auto);

        if (remaining.isEmpty())
        {
            // 出完手牌 → 该座位阵营获胜（PLAY+SETTLE 两行）
            int winnerSide = seat.getSeatNo() != null && seat.getSeatNo() == state.landlordSeat
                    ? GameDdzSeat.ROLE_LANDLORD : GameDdzSeat.ROLE_FARMER;
            return settle(room, state, winnerSide, true, auto ? "AUTO" : "FINISH", seat.getUserId(), moveNo + 1);
        }
        int nextSeat = (seat.getSeatNo() + 1) % room.getPlayerMode();
        LocalDateTime deadline = nextDeadline();
        if (roomMapper.advanceAction(room.getId(), DdzRoomStatus.PLAYING.name(), seat.getSeatNo(),
                room.getMoveCount(), nextSeat, deadline, moveNo) != 1)
        {
            throw new ServiceException("出牌失败，请刷新后重试");
        }
        return buildOutcome(room.getId(), null, seat.getUserId(), deadline);
    }

    private DdzActionOutcome pass(GameDdzRoom room, GameDdzSeat seat, boolean auto)
    {
        if (!DdzRoomStatus.PLAYING.name().equals(room.getStatus()))
        {
            throw new ServiceException("当前不在出牌阶段");
        }
        if (!Objects.equals(room.getCurrentSeat(), seat.getSeatNo()))
        {
            throw new ServiceException("还没轮到你出牌");
        }
        ReplayState state = replay(room, moveMapper.selectByRoomAsc(room.getId()));
        if (state.lastCombo == null)
        {
            throw new ServiceException("轮到你先出牌，不能过");
        }
        int moveNo = room.getMoveCount() + 1;
        insertMove(room, seat, GameDdzMove.ACTION_PASS, moveNo, null, null, null, null, null, auto);
        int nextSeat = (seat.getSeatNo() + 1) % room.getPlayerMode();
        LocalDateTime deadline = nextDeadline();
        if (roomMapper.advanceAction(room.getId(), DdzRoomStatus.PLAYING.name(), seat.getSeatNo(),
                room.getMoveCount(), nextSeat, deadline, moveNo) != 1)
        {
            throw new ServiceException("操作失败，请刷新后重试");
        }
        return buildOutcome(room.getId(), null, seat.getUserId(), deadline);
    }

    /**
     * 结算：条件 UPDATE 固化 → SETTLE 日志 → 座位胜负 → 战绩累计 → 通知 → 结算明细。
     *
     * @param winnerSide   胜方阵营（1 地主 2 农民）
     * @param byFinish     是否出完手牌触发（认输不计春天）
     * @param settleMoveNo SETTLE 行的 move_no（出完=PLAY 行 +1；认输=当前 moveCount +1）
     */
    private DdzActionOutcome settle(GameDdzRoom room, ReplayState state, int winnerSide, boolean byFinish,
            String trigger, Long actorId, int settleMoveNo)
    {
        boolean landlordWin = winnerSide == GameDdzSeat.ROLE_LANDLORD;
        int farmerPlays = 0;
        int landlordPlays = state.playCounts.getOrDefault(state.landlordSeat, 0);
        for (Map.Entry<Integer, Integer> entry : state.playCounts.entrySet())
        {
            if (!Integer.valueOf(state.landlordSeat).equals(entry.getKey()))
            {
                farmerPlays += entry.getValue();
            }
        }
        boolean spring = byFinish && landlordWin && farmerPlays == 0;
        boolean antiSpring = byFinish && !landlordWin && landlordPlays == 1;
        boolean springFlag = spring || antiSpring;
        int multiplier = Math.max(1, state.multiplier) * (springFlag ? 2 : 1);
        DdzResult result = landlordWin ? DdzResult.LANDLORD_WIN : DdzResult.FARMER_WIN;

        if (roomMapper.settleRoom(room.getId(), room.getMoveCount(), result.name(), multiplier,
                springFlag ? 1 : 0, LocalDateTime.now(), settleMoveNo) != 1)
        {
            throw new ServiceException("结算失败，房间状态已变化，请刷新");
        }
        // SETTLE 日志（审计摘要）
        GameDdzMove settleMove = new GameDdzMove();
        settleMove.setRoomId(room.getId());
        settleMove.setRoundNo(room.getRoundNo() == null ? 1 : room.getRoundNo());
        settleMove.setMoveNo(settleMoveNo);
        settleMove.setAction(GameDdzMove.ACTION_SETTLE);
        settleMove.setCardsJson("""
                {"winnerSide":%d,"result":"%s","multiplier":%d,"spring":%b,"bombTimes":%d,"trigger":"%s"}"""
                .formatted(winnerSide, result.name(), multiplier, springFlag, state.bombTimes, trigger));
        settleMove.setAutoFlag(0);
        moveMapper.insert(settleMove);

        // 座位胜负落库 + 战绩累计
        List<GameDdzSeat> seats = listSeatEntities(room.getId());
        List<GameUserStatService.SeatOutcome> statOutcomes = new ArrayList<>(seats.size());
        for (GameDdzSeat seat : seats)
        {
            boolean win = seat.getRole() != null && seat.getRole() == winnerSide;
            seat.setIsWinner(win ? 1 : 0);
            seat.setScore(scoreOf(room, seat.getSeatNo() == state.landlordSeat, win, multiplier));
            seatMapper.updateById(seat);
            statOutcomes.add(new GameUserStatService.SeatOutcome(seat.getUserId(), win, false,
                    win && springFlag));
        }
        statService.recordOutcomes(TYPE_CODE, statOutcomes);

        // 通知全员（发起者本人看着结果，不重复通知；actor==target 由监听器过滤）
        GameDdzRoom finished = roomMapper.selectById(room.getId());
        for (GameDdzSeat seat : seats)
        {
            if (Objects.equals(seat.getUserId(), actorId))
            {
                continue;
            }
            eventPublisher.publishEvent(UserModifiedEvent.of(actorId, seat.getUserId(),
                    UserModifiedEvent.DOMAIN_DDZ, finished.getId(),
                    "你们的一局斗地主已结束（房间 " + finished.getRoomNo() + "，" + result.label()
                            + "，" + multiplier + " 倍）"));
        }
        DdzActionOutcome outcome = buildOutcome(finished.getId(), "settled", actorId, null);
        outcome.setOver(buildOver(finished, state, seatMapper.selectSeatsWithUser(finished.getId()),
                result, multiplier, springFlag, state.bombTimes, trigger));
        return outcome;
    }

    /**
     * 发牌开局：DEAL 日志 + 随机先叫 + deadline（首次 WAITING→BIDDING；全不叫 BIDDING→BIDDING 重发）。
     *
     * @param nextMoveCount 本路径全部行数（入座开局=DEAL 一行 mc+1；全不叫重发=BID+DEAL 两行 mc+2）
     */
    private void dealAndStartBidding(GameDdzRoom room, int playerMode, int nextMoveCount)
    {
        int round = (room.getRoundNo() == null ? 0 : room.getRoundNo()) + 1;
        DdzRuleEngine.DdzDeal deal = DdzRuleEngine.deal(playerMode);
        Map<String, Object> dealJson = new LinkedHashMap<>();
        Map<String, List<Integer>> hands = new LinkedHashMap<>();
        for (int seat = 0; seat < playerMode; seat++)
        {
            hands.put(String.valueOf(seat), deal.hands().get(seat));
        }
        dealJson.put("hands", hands);
        dealJson.put("bottom", deal.bottom());
        GameDdzMove dealMove = new GameDdzMove();
        dealMove.setRoomId(room.getId());
        dealMove.setRoundNo(round);
        dealMove.setMoveNo(nextMoveCount);
        dealMove.setAction(GameDdzMove.ACTION_DEAL);
        dealMove.setCardsJson(writeValue(dealJson));
        dealMove.setAutoFlag(0);
        if (moveMapper.insert(dealMove) != 1)
        {
            throw new ServiceException("发牌失败，请稍后重试");
        }
        int firstSeat = ThreadLocalRandom.current().nextInt(playerMode);
        LocalDateTime deadline = nextDeadline();
        if (roomMapper.startBidding(room.getId(), room.getStatus(), room.getMoveCount(), round, firstSeat,
                deadline, nextMoveCount, LocalDateTime.now()) != 1)
        {
            throw new ServiceException("开局失败，房间状态已变化，请刷新");
        }
        // 重发/新局：座位角色与叫分重置
        for (GameDdzSeat seat : listSeatEntities(room.getId()))
        {
            seat.setRole(GameDdzSeat.ROLE_UNSET);
            seat.setBidScore(null);
            seat.setIsWinner(0);
            seatMapper.updateById(seat);
        }
        // 满员开局后清理遗留 PENDING 邀请（防迟到接受）
        ddzInviteMapper.cancelPendingByRoom(room.getId());
        room.setStatus(DdzRoomStatus.BIDDING.name());
        room.setRoundNo(round);
        room.setCurrentSeat(firstSeat);
        room.setDeadline(deadline);
        room.setMoveCount(nextMoveCount);
    }

    /** 入座（未满员校验 + 最低空位；满员即自动发牌开局） */
    private void seatIn(Long userId, GameDdzRoom room, String actionLabel)
    {
        if (!DdzRoomStatus.WAITING.name().equals(room.getStatus()))
        {
            throw new ServiceException("房间已开局或已结束，无法" + actionLabel);
        }
        if (roomMapper.countActiveByUser(userId) >= MAX_ACTIVE_ROOMS
                && seatMapper.selectOne(seatQuery(room.getId(), userId)) == null)
        {
            throw new ServiceException("你参与的未结束斗地主房间已达上限（" + MAX_ACTIVE_ROOMS + " 个）");
        }
        List<GameDdzSeat> seats = listSeatEntities(room.getId());
        if (seats.stream().anyMatch(seat -> Objects.equals(seat.getUserId(), userId)))
        {
            throw new ServiceException("你已在该房间内");
        }
        if (seats.size() >= room.getPlayerMode())
        {
            throw new ServiceException("房间已满员");
        }
        Set<Integer> taken = new HashSet<>();
        seats.forEach(seat -> taken.add(seat.getSeatNo()));
        int freeSeat = 0;
        while (taken.contains(freeSeat))
        {
            freeSeat++;
        }
        insertSeat(room.getId(), freeSeat, userId);
        if (seats.size() + 1 >= room.getPlayerMode())
        {
            dealAndStartBidding(room, room.getPlayerMode(), room.getMoveCount() + 1);
        }
    }

    private void insertSeat(Long roomId, int seatNo, Long userId)
    {
        GameDdzSeat seat = new GameDdzSeat();
        seat.setRoomId(roomId);
        seat.setSeatNo(seatNo);
        seat.setUserId(userId);
        seat.setRole(GameDdzSeat.ROLE_UNSET);
        seat.setIsWinner(0);
        seat.setRematch(0);
        if (seatMapper.insert(seat) != 1)
        {
            throw new ServiceException("入座失败，请稍后重试");
        }
    }

    private void insertMove(GameDdzRoom room, GameDdzSeat seat, String action, int moveNo, Integer bidScore,
            String cardsJson, String comboType, Integer comboRank, Integer multiplierAfter, boolean auto)
    {
        GameDdzMove move = new GameDdzMove();
        move.setRoomId(room.getId());
        move.setRoundNo(room.getRoundNo() == null ? 1 : room.getRoundNo());
        move.setMoveNo(moveNo);
        move.setSeatNo(seat.getSeatNo());
        move.setUserId(seat.getUserId());
        move.setAction(action);
        move.setBidScore(bidScore);
        move.setCardsJson(cardsJson);
        move.setComboType(comboType);
        move.setComboRank(comboRank);
        move.setMultiplierAfter(multiplierAfter);
        move.setAutoFlag(auto ? 1 : 0);
        if (moveMapper.insert(move) != 1)
        {
            throw new ServiceException("操作失败，请稍后重试");
        }
    }

    // ==================== 快照构建 ====================

    /** 为房间全员构建个性化状态快照（手牌/可出性按人过滤；结算房附带 over） */
    private Map<Long, DdzStateVO> buildStates(GameDdzRoom room, List<DdzSeatVO> seatVOs,
            List<GameDdzMove> moves)
    {
        ReplayState state = replay(room, moves);
        boolean settled = DdzRoomStatus.SETTLED.name().equals(room.getStatus());
        DdzOverVO over = null;
        if (settled)
        {
            DdzResult result = room.getResult() == null ? null : DdzResult.valueOf(room.getResult());
            over = buildOver(room, state, seatVOs, result, room.getMultiplier(),
                    room.getSpringFlag() != null && room.getSpringFlag() == 1, state.bombTimes, null);
        }
        GameMatchVO match = matchOf(room);
        Map<Long, DdzStateVO> result = new LinkedHashMap<>();
        for (DdzSeatVO seatVO : seatVOs)
        {
            if (seatVO.getUserId() == null)
            {
                continue;
            }
            DdzStateVO vo = new DdzStateVO();
            vo.setRoomId(room.getId());
            vo.setRoomNo(room.getRoomNo());
            vo.setGameType(TYPE_CODE);
            vo.setPlayerMode(room.getPlayerMode());
            vo.setStatus(room.getStatus());
            vo.setRoundNo(room.getRoundNo());
            vo.setOwnerId(room.getOwnerId());
            vo.setMySeat(seatVO.getSeatNo());
            vo.setSeats(fillSeatViews(seatVOs, state));
            vo.setLandlordSeat(state.landlordDecided ? state.landlordSeat : null);
            vo.setBidScore(state.landlordDecided ? state.bidScore : null);
            vo.setMultiplier(state.landlordDecided ? state.multiplier : null);
            vo.setCurrentSeat(room.getCurrentSeat());
            vo.setDeadline(toEpochMillis(room.getDeadline()));
            List<Integer> myHand = state.hands.getOrDefault(seatVO.getSeatNo(), List.of());
            vo.setMyHand(new ArrayList<>(myHand));
            boolean myTurn = room.getCurrentSeat() != null && room.getCurrentSeat().equals(seatVO.getSeatNo())
                    && DdzRoomStatus.isRunning(room.getStatus());
            vo.setMyTurn(myTurn);
            boolean playing = DdzRoomStatus.PLAYING.name().equals(room.getStatus());
            vo.setMustLead(myTurn && playing && state.lastCombo == null);
            vo.setCanPlay(myTurn && playing && DdzRuleEngine.existsPlay(myHand, state.lastCombo));
            vo.setBottomCards(state.landlordDecided ? new ArrayList<>(state.bottom) : null);
            vo.setBids(new ArrayList<>(state.bids));
            vo.setLastActions(new ArrayList<>(state.lastActionBySeat.values()));
            vo.setOver(over);
            vo.setMatch(match);
            vo.setServerTime(System.currentTimeMillis());
            result.put(seatVO.getUserId(), vo);
        }
        return result;
    }

    /** 座位视图补牌数（cardCount 由重放推导） */
    private List<DdzSeatVO> fillSeatViews(List<DdzSeatVO> seatVOs, ReplayState state)
    {
        for (DdzSeatVO seatVO : seatVOs)
        {
            List<Integer> hand = state.hands.get(seatVO.getSeatNo());
            seatVO.setCardCount(hand == null ? 0 : hand.size());
        }
        return seatVOs;
    }

    /** 结算明细（全员亮牌 + 倍数拆解；scoreDelta 地主 1 对 N-1 仅展示无资产） */
    private DdzOverVO buildOver(GameDdzRoom room, ReplayState state, List<DdzSeatVO> seatVOs,
            DdzResult result, Integer multiplier, boolean spring, Integer bombTimes, String trigger)
    {
        boolean landlordWin = result == DdzResult.LANDLORD_WIN;
        int winnerSide = landlordWin ? GameDdzSeat.ROLE_LANDLORD : GameDdzSeat.ROLE_FARMER;
        int effectiveMultiplier = multiplier == null ? 0 : multiplier;
        DdzOverVO over = new DdzOverVO();
        over.setRoomId(room.getId());
        over.setRoomNo(room.getRoomNo());
        over.setResult(result == null ? null : result.name());
        over.setResultLabel(result == null ? "" : result.label());
        over.setWinnerSide(winnerSide);
        over.setMultiplier(effectiveMultiplier);
        over.setBidScore(room.getBidScore());
        over.setBombTimes(bombTimes);
        over.setSpring(spring);
        over.setSpringLabel(spring ? (landlordWin ? "春天" : "反春天") : "");
        over.setBottomCards(new ArrayList<>(state.bottom));
        over.setTrigger(trigger);
        over.setEndTime(room.getEndTime() == null ? null : room.getEndTime().toString());
        List<DdzSeatVO> seats = new ArrayList<>(seatVOs.size());
        for (DdzSeatVO seatVO : seatVOs)
        {
            boolean win = seatVO.getRole() != null && seatVO.getRole() == winnerSide;
            seatVO.setIsWinner(win ? 1 : 0);
            List<Integer> hand = state.hands.get(seatVO.getSeatNo());
            seatVO.setCardCount(hand == null ? 0 : hand.size());
            seatVO.setHand(hand == null ? List.of() : new ArrayList<>(hand));
            boolean isLandlord = seatVO.getSeatNo() != null && seatVO.getSeatNo() == state.landlordSeat;
            seatVO.setScoreDelta(scoreOf(room, isLandlord, win, effectiveMultiplier));
            seats.add(seatVO);
        }
        over.setSeats(seats);
        return over;
    }

    /** 单局得分：农民各按倍数输赢，地主承担全部农民的输赢 */
    private static int scoreOf(GameDdzRoom room, boolean landlord, boolean win, int multiplier)
    {
        return (win ? 1 : -1) * multiplier * (landlord ? room.getPlayerMode() - 1 : 1);
    }

    /** 多局进度和累计得分，单局房间返回 null */
    private GameMatchVO matchOf(GameDdzRoom room)
    {
        if (room.getMatchId() == null)
        {
            return null;
        }
        boolean settled = DdzRoomStatus.SETTLED.name().equals(room.getStatus());
        Long nextRoomId = settled ? roomMapper.selectNextRoundRoomId(room.getMatchId(), room.getMatchRound()) : null;
        return GameMatchRounds.view(room.getMatchId(), room.getMatchRounds(), room.getMatchRound(), settled,
                nextRoomId, roomMapper.selectMatchScores(room.getMatchId(), room.getMatchRound()));
    }

    /** 把新房间记为多局对战的首局 */
    private void beginMatch(GameDdzRoom room, Integer rounds)
    {
        if (rounds == null)
        {
            return;
        }
        room.setMatchId(room.getId());
        room.setMatchRounds(rounds);
        room.setMatchRound(1);
        if (roomMapper.updateById(room) != 1)
        {
            throw new ServiceException("创建房间失败，请稍后重试");
        }
    }

    /** 动作结果装配（重查房间/座位/动作，构建全员快照 + 推送元数据） */
    private DdzActionOutcome buildOutcome(Long roomId, String eventAction, Long actorId, LocalDateTime deadline)
    {
        GameDdzRoom room = requireRoom(roomId);
        List<DdzSeatVO> seats = seatMapper.selectSeatsWithUser(roomId);
        seats.forEach(seat -> seat.setOwner(Objects.equals(seat.getUserId(), room.getOwnerId())));
        DdzActionOutcome outcome = new DdzActionOutcome();
        outcome.setRoomId(roomId);
        outcome.setRoomNo(room.getRoomNo());
        outcome.setStates(buildStates(room, seats, moveMapper.selectByRoomAsc(roomId)));
        outcome.setMemberUserIds(seats.stream().map(DdzSeatVO::getUserId).filter(Objects::nonNull).toList());
        outcome.setDeadline(deadline != null ? deadline : room.getDeadline());
        outcome.setEventAction(eventAction);
        outcome.setActorUserId(actorId);
        return outcome;
    }

    // ==================== 校验与辅助 ====================

    private GameDdzRoom requireRoom(Long roomId)
    {
        GameDdzRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            throw new ServiceException("房间不存在");
        }
        return room;
    }

    private LambdaQueryWrapper<GameDdzSeat> seatQuery(Long roomId, Long userId)
    {
        LambdaQueryWrapper<GameDdzSeat> wrapper = new LambdaQueryWrapper<GameDdzSeat>()
                .eq(GameDdzSeat::getRoomId, roomId);
        if (userId != null)
        {
            wrapper.eq(GameDdzSeat::getUserId, userId);
        }
        return wrapper;
    }

    private GameDdzSeat requireMySeat(Long roomId, Long userId)
    {
        GameDdzSeat seat = seatMapper.selectOne(seatQuery(roomId, userId));
        if (seat == null)
        {
            throw new ServiceException("你不在该房间内");
        }
        return seat;
    }

    private GameDdzSeat requireMember(Long roomId, Long userId)
    {
        return requireMySeat(roomId, userId);
    }

    private List<GameDdzSeat> listSeatEntities(Long roomId)
    {
        return seatMapper.selectList(new LambdaQueryWrapper<GameDdzSeat>()
                .eq(GameDdzSeat::getRoomId, roomId).orderByAsc(GameDdzSeat::getSeatNo));
    }

    private void requireTypeEnabled()
    {
        GameType type = typeMapper.selectById(TYPE_CODE);
        if (type == null || type.getEnabled() == null || type.getEnabled() != 1)
        {
            throw new ServiceException("斗地主暂未开放");
        }
    }

    private String typeName()
    {
        GameType type = typeMapper.selectById(TYPE_CODE);
        return type == null ? "斗地主" : type.getName();
    }

    private LocalDateTime nextDeadline()
    {
        return LocalDateTime.now().plusSeconds(actionTimeoutSeconds);
    }

    private Long toEpochMillis(LocalDateTime deadline)
    {
        return deadline == null ? null
                : deadline.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private String writeValue(Object value)
    {
        try
        {
            return objectMapper.writeValueAsString(value);
        }
        catch (Exception exception)
        {
            throw new ServiceException("数据序列化失败");
        }
    }

    private Map<Integer, List<Integer>> parseDealHands(GameDdzMove dealMove, int playerMode)
    {
        Map<Integer, List<Integer>> hands = new TreeMap<>();
        try
        {
            JsonNode handsNode = objectMapper.readTree(dealMove.getCardsJson()).path("hands");
            for (int seat = 0; seat < playerMode; seat++)
            {
                List<Integer> cards = new ArrayList<>();
                JsonNode seatCards = handsNode.path(String.valueOf(seat));
                if (seatCards.isArray())
                {
                    seatCards.forEach(card -> cards.add(card.asInt()));
                }
                hands.put(seat, cards);
            }
        }
        catch (Exception exception)
        {
            log.warn("发牌 JSON 解析失败：roomId={}，reason={}", dealMove.getRoomId(), exception.getMessage());
        }
        return hands;
    }

    /** 取消房间内全部待响应邀请（先快照受邀人发 im 卡片取消事件，再置 CANCELED） */
    private void cancelPendingInvites(Long roomId)
    {
        List<Long> inviteeIds = ddzInviteMapper.selectPendingInviteeIds(roomId);
        if (inviteeIds.isEmpty())
        {
            return;
        }
        ddzInviteMapper.cancelPendingByRoom(roomId);
        GameDdzRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            return;
        }
        for (Long inviteeId : inviteeIds)
        {
            List<GameInvite> invites = ddzInviteMapper.selectList(
                    new LambdaQueryWrapper<GameInvite>()
                            .eq(GameInvite::getRoomId, roomId)
                            .eq(GameInvite::getInviteeId, inviteeId)
                            .eq(GameInvite::getGameType, TYPE_CODE)
                            .orderByDesc(GameInvite::getId));
            GameInvite latest = invites.isEmpty() ? null : invites.get(0);
            if (latest == null)
            {
                continue;
            }
            eventPublisher.publishEvent(new GameInviteEvent(latest.getId(), roomId, room.getRoomNo(),
                    TYPE_CODE, typeName(), latest.getInviterId(), inviteeId, GameInviteEvent.STATUS_CANCELED));
        }
    }

    /** 房间解散/流局的铃铛通知（除发起人外全员） */
    private void publishRoomEvents(GameDdzRoom room, Long actorId, String text)
    {
        for (GameDdzSeat seat : listSeatEntities(room.getId()))
        {
            if (Objects.equals(seat.getUserId(), actorId))
            {
                continue;
            }
            eventPublisher.publishEvent(UserModifiedEvent.of(actorId, seat.getUserId(),
                    UserModifiedEvent.DOMAIN_DDZ, room.getId(), text));
        }
    }

    private DdzInviteVO fillInvite(DdzInviteVO invite)
    {
        if (invite != null)
        {
            invite.setGameName(typeName());
        }
        return invite;
    }

    private void fillSeats(List<DdzRoomItemVO> rooms)
    {
        if (rooms.isEmpty())
        {
            return;
        }
        List<DdzSeatVO> seats = seatMapper.selectSeatsWithUserBatch(
                rooms.stream().map(DdzRoomItemVO::getRoomId).toList());
        Map<Long, List<DdzSeatVO>> byRoom = new HashMap<>();
        for (DdzSeatVO seat : seats)
        {
            byRoom.computeIfAbsent(seat.getRoomId(), key -> new ArrayList<>()).add(seat);
        }
        for (DdzRoomItemVO room : rooms)
        {
            room.setSeats(byRoom.getOrDefault(room.getRoomId(), List.of()));
            if (room.getResult() != null)
            {
                try
                {
                    room.setResultLabel(DdzResult.valueOf(room.getResult()).label());
                }
                catch (IllegalArgumentException ignored)
                {
                    room.setResultLabel(room.getResult());
                }
            }
        }
    }

    private void fillMyFlags(List<DdzRoomItemVO> rooms, Long userId)
    {
        for (DdzRoomItemVO room : rooms)
        {
            DdzSeatVO mine = room.getSeats() == null ? null : room.getSeats().stream()
                    .filter(seat -> userId.equals(seat.getUserId()))
                    .findFirst().orElse(null);
            room.setMySeat(mine == null ? -1 : mine.getSeatNo());
            room.setMyRole(mine == null || mine.getRole() == null ? 0 : mine.getRole());
            room.setMyWinner(mine != null && mine.getIsWinner() != null && mine.getIsWinner() == 1);
        }
    }

    private int seatOf(List<DdzSeatVO> seats, Long userId)
    {
        return seats.stream()
                .filter(seat -> userId.equals(seat.getUserId()))
                .map(DdzSeatVO::getSeatNo)
                .findFirst().orElse(-1);
    }

    private void expireStale()
    {
        roomMapper.expireStaleRooms(LocalDateTime.now().minusHours(STALE_ROOM_HOURS));
    }

    /** 房间号：D + yyMMddHHmmss + 4 位 base36 随机（与 gomoku 的 G 前缀区分；唯一键兜底） */
    private String generateRoomNo()
    {
        LocalDateTime now = LocalDateTime.now();
        String stamp = String.format("%02d%02d%02d%02d%02d%02d",
                now.getYear() % 100, now.getMonthValue(), now.getDayOfMonth(),
                now.getHour(), now.getMinute(), now.getSecond());
        String random = Integer.toString(ThreadLocalRandom.current().nextInt(0, 36 * 36 * 36 * 36), 36);
        return "D" + stamp + String.format("%4s", random).replace(' ', '0').toUpperCase();
    }

    private void requireValidId(Long id, String message)
    {
        if (id == null || id <= 0)
        {
            throw new ServiceException(message);
        }
    }

    private void requireLogin(Long userId)
    {
        if (userId == null)
        {
            throw new ServiceException("登录状态无效");
        }
    }
}
