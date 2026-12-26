package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.dto.MahjongActionRequest;
import com.lxq.cloud.module.game.dto.MahjongCreateRoomRequest;
import com.lxq.cloud.module.game.entity.GameInvite;
import com.lxq.cloud.module.game.entity.GameMahjongMove;
import com.lxq.cloud.module.game.entity.GameMahjongRoom;
import com.lxq.cloud.module.game.entity.GameMahjongRoomMessage;
import com.lxq.cloud.module.game.entity.GameMahjongSeat;
import com.lxq.cloud.module.game.entity.GameType;
import com.lxq.cloud.module.game.enums.GameInviteStatus;
import com.lxq.cloud.module.game.mapper.GameInviteMapper;
import com.lxq.cloud.module.game.mapper.GameMahjongMoveMapper;
import com.lxq.cloud.module.game.mapper.GameMahjongRoomMapper;
import com.lxq.cloud.module.game.mapper.GameMahjongRoomMessageMapper;
import com.lxq.cloud.module.game.mapper.GameMahjongSeatMapper;
import com.lxq.cloud.module.game.mapper.GameTypeMapper;
import com.lxq.cloud.module.game.mapper.MahjongInviteMapper;
import com.lxq.cloud.module.game.mahjong.engine.MahjongAction;
import com.lxq.cloud.module.game.mahjong.engine.MahjongAudit;
import com.lxq.cloud.module.game.mahjong.engine.MahjongBotBrain;
import com.lxq.cloud.module.game.mahjong.engine.MahjongEngine;
import com.lxq.cloud.module.game.mahjong.engine.MahjongGameState;
import com.lxq.cloud.module.game.mahjong.engine.MahjongPlayerState;
import com.lxq.cloud.module.game.mahjong.engine.MahjongRuleConfig;
import com.lxq.cloud.module.game.mahjong.engine.MahjongViewBuilder;
import com.lxq.cloud.module.game.mahjong.enums.MahjongActionType;
import com.lxq.cloud.module.game.mahjong.enums.MahjongPhase;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.MahjongInviteVO;
import com.lxq.cloud.module.game.vo.MahjongMoveVO;
import com.lxq.cloud.module.game.vo.GameMatchVO;
import com.lxq.cloud.module.game.vo.MahjongRematchVO;
import com.lxq.cloud.module.game.vo.MahjongRoomItemVO;
import com.lxq.cloud.module.game.vo.MahjongRoomMessageVO;
import com.lxq.cloud.module.game.vo.MahjongSeatVO;
import com.lxq.cloud.module.game.vo.MahjongStateVO;
import com.lxq.common.core.event.GameInviteEvent;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.exception.ServiceException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 红中麻将房间服务（创建/按号加入/准备/机器人/开局/动作/超时/结算/再来一局/大厅/历史）。
 *
 * <p>状态管理：内存权威 MahjongGameState（房间条带锁内变更）+ 全量快照 JSON 落库
 * （game_mahjong_room.state_json，条件 UPDATE 乐观锁）+ game_mahjong_move 审计日志。
 * 引擎输出按人脱敏快照（MahjongViewBuilder）推送给全员，断线重连走 REST 详情同源。
 *
 * <p>缓存纪律（牛马杀 2026-09-17 事故教训）：引擎在缓存态上就地修改，事务回滚不回滚缓存——
 * 任何异常（含合法校验拒绝）都必须丢弃缓存，否则内存态与 DB 快照分叉。
 *
 * <p>结算固化：座位冗余列（score/fan_total/is_winner/is_dealer）+ game_user_stat 累计（仅真人）
 * + 终局通知（DOMAIN_MAHJONG 铃铛）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MahjongRoomService
{
    public static final String TYPE_CODE = "mahjong";

    /** 单人同时参与的未结束麻将房间上限（防刷房） */
    private static final int MAX_ACTIVE_ROOMS = 3;

    /** 邀请有效期（分钟） */
    private static final int INVITE_TTL_MINUTES = 5;

    /** 未开局房间的惰性过期时长（小时） */
    private static final int STALE_ROOM_HOURS = 24;

    private static final int MAX_PAGE_SIZE = 50;

    private static final Map<String, String> ACTION_LABELS = Map.of(
            MahjongEngine.AUDIT_START, "开局",
            MahjongEngine.AUDIT_DRAW, "摸牌",
            MahjongEngine.AUDIT_DISCARD, "出牌",
            MahjongEngine.AUDIT_CHI, "吃",
            MahjongEngine.AUDIT_PENG, "碰",
            MahjongEngine.AUDIT_GANG, "杠",
            MahjongEngine.AUDIT_PASS, "过",
            MahjongEngine.AUDIT_HU, "胡牌",
            MahjongEngine.AUDIT_DRAW_GAME, "流局",
            MahjongEngine.AUDIT_SETTLE, "结算");

    private final GameMahjongRoomMapper roomMapper;

    private final GameMahjongSeatMapper seatMapper;

    private final GameMahjongMoveMapper moveMapper;

    private final GameMahjongRoomMessageMapper messageMapper;

    private final MahjongInviteMapper mahjongInviteMapper;

    private final GameInviteMapper inviteMapper;

    private final GameTypeMapper typeMapper;

    private final GameUserStatService statService;

    private final GameRoomAccessService accessService;

    private final ObjectMapper objectMapper;

    private final ApplicationEventPublisher eventPublisher;

    /** 单步限时（秒）：出牌与碰杠应答共用；超时=系统代打最无用的牌/过 */
    @Value("${game.mahjong.action-timeout-seconds:30}")
    private int actionTimeoutSeconds;

    private MahjongEngine engine;

    @PostConstruct
    public void init()
    {
        engine = new MahjongEngine(actionTimeoutSeconds);
    }

    /** 房间条带锁（roomId 哈希取槽）：串行化同房间的入座/动作/超时/机器人 */
    private final Object[] roomLocks = createLocks();

    /** 内存态缓存（roomId → 引擎态；version 与 room.state_version 一致才可用） */
    private final Map<Long, CachedState> stateCache = new ConcurrentHashMap<>();

    private record CachedState(MahjongGameState state, int version)
    {
    }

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

    // ==================== 动作结果载体 ====================

    /** 动作结果（全员个人快照 + 推送元数据） */
    public static class MahjongOutcome
    {
        public Long roomId;

        public String roomNo;

        /** 接收者 userId → 个人脱敏快照 */
        public Map<Long, MahjongStateVO> states = new LinkedHashMap<>();

        /** 人类成员 ID（推送目标） */
        public List<Long> memberUserIds = new ArrayList<>();

        public LocalDateTime deadline;

        public String eventAction;

        public Long actorUserId;

        /** 终局明细（结算推送用） */
        public com.lxq.cloud.module.game.vo.MahjongOverVO over;

        /** 引擎态（实时层判断是否调度机器人） */
        public MahjongGameState state;
    }

    // ==================== 房间生命周期 ====================

    /** 创建房间（WAITING；创建者即 0 号座位=庄家；withBots=true 机器人补满并直接开局） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome createRoom(Long userId, MahjongCreateRoomRequest request)
    {
        requireLogin(userId);
        MahjongRuleConfig rule = request == null || request.getRule() == null
                ? MahjongRuleConfig.defaults() : request.getRule();
        rule.normalize();
        Integer rounds = GameMatchRounds.normalize(request == null ? null : request.getRounds());
        requireTypeEnabled();
        if (roomMapper.countActiveByUser(userId) >= MAX_ACTIVE_ROOMS)
        {
            throw new ServiceException("你参与的未结束麻将房间已达上限（" + MAX_ACTIVE_ROOMS + " 个）");
        }
        GameMahjongRoom room = new GameMahjongRoom();
        room.setRoomNo(generateRoomNo());
        room.setGameType(TYPE_CODE);
        room.setOwnerId(userId);
        room.setAccessMode(GameRoomAccessService.normalize(request == null ? null : request.getAccessMode()));
        room.setStatus(GameMahjongRoom.STATUS_WAITING);
        room.setRuleJson(writeRule(rule));
        room.setIncludeHonors(rule.isIncludeHonors() ? 1 : 0);
        room.setTurnNo(0);
        room.setStateVersion(0);
        room.setMoveCount(0);
        if (roomMapper.insert(room) != 1)
        {
            throw new ServiceException("创建房间失败，请稍后重试");
        }
        beginMatch(room, rounds);
        insertSeat(room.getId(), 0, userId, 0);
        boolean withBots = request != null && Boolean.TRUE.equals(request.getWithBots());
        if (withBots)
        {
            for (int seatNo = 1; seatNo < MahjongEngine.PLAYERS; seatNo++)
            {
                insertSeat(room.getId(), seatNo, botVirtualId(seatNo), 1);
            }
        }
        MahjongOutcome outcome = buildWaitingOutcome(room.getId(), "created", userId);
        if (withBots)
        {
            outcome = startInternal(userId, room.getId());
        }
        return outcome;
    }

    /** 将机器人代开的房间清空，首个入座者接管房主。 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public void convertToBotOpenRoom(Long roomId)
    {
        GameMahjongRoom room = requireRoom(roomId);
        if (!GameMahjongRoom.STATUS_WAITING.equals(room.getStatus())) throw new ServiceException("房间当前不可转换");
        seatMapper.delete(new LambdaQueryWrapper<GameMahjongSeat>().eq(GameMahjongSeat::getRoomId, roomId));
        room.setOwnerId(-2L);
        roomMapper.updateById(room);
    }

    public void expireBotOpenRooms(LocalDateTime cutoff)
    {
        roomMapper.selectList(new LambdaQueryWrapper<GameMahjongRoom>().eq(GameMahjongRoom::getOwnerId, -2L)
                .eq(GameMahjongRoom::getStatus, GameMahjongRoom.STATUS_WAITING).lt(GameMahjongRoom::getCreateTime, cutoff))
                .forEach(room -> { room.setStatus(GameMahjongRoom.STATUS_EXPIRED); roomMapper.updateById(room); });
    }

    /** 按房间号加入（WAITING 且未满员） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome joinByNo(Long userId, String roomNo)
    {
        requireLogin(userId);
        if (roomNo == null || roomNo.isBlank())
        {
            throw new ServiceException("请输入房间号");
        }
        GameMahjongRoom room = roomMapper.selectOne(new LambdaQueryWrapper<GameMahjongRoom>()
                .eq(GameMahjongRoom::getRoomNo, roomNo.strip().toUpperCase()));
        if (room == null)
        {
            throw new ServiceException("房间不存在，请核对房间号");
        }
        synchronized (lockFor(room.getId()))
        {
            room = requireRoom(room.getId());
            if (Objects.equals(room.getOwnerId(), -2L)) { room.setOwnerId(userId); roomMapper.updateById(room); }
            accessService.requireAllowed(room.getAccessMode(), room.getOwnerId(), userId, true);
            seatIn(userId, room);
            return buildWaitingOutcome(room.getId(), "joined", userId);
        }
    }

    /** 大厅直接加入（WAITING 且未满员） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome joinRoom(Long userId, Long roomId)
    {
        return joinRoom(userId, roomId, false);
    }

    /** 通过群聊游戏卡片加入时视为持有房间链接，跳过好友/房号模式限制。 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome joinRoom(Long userId, Long roomId, boolean viaLink)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameMahjongRoom room = requireRoom(roomId);
            if (Objects.equals(room.getOwnerId(), -2L)) { room.setOwnerId(userId); roomMapper.updateById(room); }
            if (!viaLink) accessService.requireAllowed(room.getAccessMode(), room.getOwnerId(), userId, false);
            seatIn(userId, room);
            return buildWaitingOutcome(roomId, "joined", userId);
        }
    }

    /** 准备/取消准备（仅展示：满 4 人房主即可开始，不强制全员准备） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome ready(Long userId, Long roomId, boolean ready)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameMahjongRoom room = requireRoom(roomId);
            if (!GameMahjongRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始，无需准备");
            }
            GameMahjongSeat seat = requireMySeat(roomId, userId);
            if (Objects.equals(room.getOwnerId(), userId))
            {
                return buildWaitingOutcome(roomId, null, userId);
            }
            seat.setReady(ready ? GameMahjongSeat.FLAG_YES : GameMahjongSeat.FLAG_NO);
            seatMapper.updateById(seat);
            return buildWaitingOutcome(roomId, "ready", userId);
        }
    }

    /** 房主加机器人（WAITING 期；补到 4 人为止） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome addBot(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameMahjongRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以添加机器人");
            }
            if (!GameMahjongRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始，无法添加机器人");
            }
            List<GameMahjongSeat> seats = listSeatEntities(roomId);
            if (seats.size() >= MahjongEngine.PLAYERS)
            {
                throw new ServiceException("房间已满员");
            }
            int freeSeat = freeSeat(seats);
            insertSeat(roomId, freeSeat, botVirtualId(freeSeat), 1);
            return buildWaitingOutcome(roomId, "bot_added", userId);
        }
    }

    /** 房主移除机器人（WAITING 期） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome removeBot(Long userId, Long roomId, Integer seatNo)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameMahjongRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以移除机器人");
            }
            if (!GameMahjongRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始，无法移除机器人");
            }
            GameMahjongSeat seat = seatMapper.selectOne(seatMapper.seatQuery(roomId, null)
                    .eq(GameMahjongSeat::getSeatNo, seatNo));
            if (seat == null || seat.getIsBot() == null || seat.getIsBot() != 1)
            {
                throw new ServiceException("该座位不是机器人");
            }
            seatMapper.deleteById(seat.getId());
            return buildWaitingOutcome(roomId, "bot_removed", userId);
        }
    }

    /** 房主开始游戏（WAITING；须满 4 人，准备标记仅展示） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome startGame(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameMahjongRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以开始游戏");
            }
            if (!GameMahjongRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始或已结束");
            }
            return startInternal(userId, roomId);
        }
    }

    /** 开局内部实现（锁内调用）：洗牌发牌、庄家摸牌，状态 PLAYING + 首份快照 */
    private MahjongOutcome startInternal(Long userId, Long roomId)
    {
        GameMahjongRoom room = requireRoom(roomId);
        List<GameMahjongSeat> seats = listSeatEntities(roomId);
        if (seats.size() != MahjongEngine.PLAYERS)
        {
            throw new ServiceException("红中麻将需要 4 名玩家（当前 " + seats.size() + " 人）");
        }
        MahjongRuleConfig rule = readRule(room.getRuleJson());
        Map<Integer, String> names = new HashMap<>();
        for (MahjongSeatVO base : buildSeatBases(roomId, seats))
        {
            names.put(base.getSeatNo(), base.getNickName());
        }
        List<MahjongEngine.MahjongSeatInit> inits = seats.stream()
                .map(seat -> new MahjongEngine.MahjongSeatInit(seat.getUserId(),
                        seat.getIsBot() != null && seat.getIsBot() == 1,
                        names.get(seat.getSeatNo()) != null ? names.get(seat.getSeatNo())
                                : MahjongViewBuilder.botName(seat.getSeatNo())))
                .toList();
        MahjongEngine.MahjongStart start = engine.newGame(roomId, inits, rule, new SecureRandom());
        MahjongGameState state = start.state();
        int totalMoves = start.audits().size();
        if (roomMapper.commitState(room.getId(), GameMahjongRoom.STATUS_WAITING, 0,
                GameMahjongRoom.STATUS_PLAYING, state.getTurnNo(), phaseName(state),
                currentSeatOf(state), deadlineOf(state), writeValue(state), totalMoves,
                null, null, null, LocalDateTime.now()) != 1)
        {
            throw new ServiceException("开局失败，房间状态已变化，请刷新");
        }
        state.setVersion(1);
        stateCache.put(roomId, new CachedState(state, 1));
        insertAudits(roomId, toMoves(roomId, 0, state, start.audits(), seats));
        mahjongInviteMapper.cancelPendingByRoom(roomId);
        return buildOutcome(room.getId(), "started", userId, state);
    }

    /**
     * 退出房间：WAITING 成员退出=释放座位（房主退出=解散房间）；
     * PLAYING 成员退出=整房流局（ABORTED 不计战绩）。
     */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome leaveRoom(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameMahjongRoom room = requireRoom(roomId);
            GameMahjongSeat seat = requireMySeat(roomId, userId);
            if (GameMahjongRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                if (Objects.equals(room.getOwnerId(), userId))
                {
                    return cancelInternal(room, userId);
                }
                seatMapper.deleteById(seat.getId());
                return buildWaitingOutcome(roomId, "left", userId);
            }
            if (GameMahjongRoom.STATUS_PLAYING.equals(room.getStatus()))
            {
                cancelPendingInvites(roomId);
                room.setStatus(GameMahjongRoom.STATUS_ABORTED);
                room.setDeadline(null);
                room.setCurrentSeat(null);
                roomMapper.updateById(room);
                stateCache.remove(roomId);
                publishRoomEvents(room, userId, "麻将房间 " + room.getRoomNo() + " 因成员退出已流局");
                return buildFinishedOutcome(roomId, "aborted", userId);
            }
            throw new ServiceException("对局已结束，无需退出");
        }
    }

    /** 房主取消未开局房间（关联待响应邀请一并取消） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome cancelRoom(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameMahjongRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以取消房间");
            }
            if (!GameMahjongRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始或已结束，无法取消");
            }
            return cancelInternal(room, userId);
        }
    }

    private MahjongOutcome cancelInternal(GameMahjongRoom room, Long actorId)
    {
        cancelPendingInvites(room.getId());
        room.setStatus(GameMahjongRoom.STATUS_CANCELED);
        roomMapper.updateById(room);
        publishRoomEvents(room, actorId, "房主解散了麻将房间 " + room.getRoomNo());
        return buildFinishedOutcome(room.getId(), "canceled", actorId);
    }

    // ==================== 邀请（复用 game_invite） ====================

    /** 邀请好友入座 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongInviteVO invite(Long userId, Long roomId, Long inviteeId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireValidId(inviteeId, "受邀用户ID不合法");
        synchronized (lockFor(roomId))
        {
            GameMahjongRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以发送邀请");
            }
            if (!GameMahjongRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("房间已开局或已结束，无法邀请");
            }
            if (Objects.equals(inviteeId, userId))
            {
                throw new ServiceException("不能邀请自己");
            }
            if (mahjongInviteMapper.selectAvailableUserId(inviteeId) == null)
            {
                throw new ServiceException("受邀用户不存在或不可用");
            }
            if (seatMapper.selectOne(seatMapper.seatQuery(roomId, inviteeId)) != null)
            {
                throw new ServiceException("对方已在房间内");
            }
            inviteMapper.expireStaleInvites();
            if (mahjongInviteMapper.selectPendingId(roomId, inviteeId) != null)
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
            if (mahjongInviteMapper.insert(invite) != 1)
            {
                throw new ServiceException("发送邀请失败，请稍后重试");
            }
            MahjongRuleConfig rule = readRule(room.getRuleJson());
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, inviteeId,
                    UserModifiedEvent.DOMAIN_MAHJONG_INVITE, invite.getId(),
                    "邀请你加入麻将房间 " + room.getRoomNo() + "（" + rule.poolSize() + " 张牌）"));
            eventPublisher.publishEvent(new GameInviteEvent(invite.getId(), roomId, room.getRoomNo(),
                    TYPE_CODE, typeName(), userId, inviteeId, GameInviteEvent.STATUS_PENDING));
            MahjongInviteVO fresh = mahjongInviteMapper.selectMahjongPendingByInvitee(inviteeId).stream()
                    .filter(item -> Objects.equals(item.getId(), invite.getId()))
                    .findFirst().orElse(null);
            if (fresh != null)
            {
                fresh.setGameName(typeName());
            }
            return fresh;
        }
    }

    /** 我的待响应麻将邀请 */
    public List<MahjongInviteVO> pendingInvites(Long userId)
    {
        requireLogin(userId);
        inviteMapper.expireStaleInvites();
        expireStale();
        return mahjongInviteMapper.selectMahjongPendingByInvitee(userId).stream()
                .peek(invite -> invite.setGameName(typeName())).toList();
    }

    /** 接受邀请=入座 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome acceptInvite(Long userId, Long inviteId)
    {
        requireLogin(userId);
        requireValidId(inviteId, "邀请ID不合法");
        inviteMapper.expireStaleInvites();
        GameInvite invite = mahjongInviteMapper.selectById(inviteId);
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
            GameMahjongRoom room = requireRoom(roomId);
            if (!GameMahjongRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                invite.setStatus(GameInviteStatus.EXPIRED.name());
                mahjongInviteMapper.updateById(invite);
                throw new ServiceException("房间已开局，邀请失效");
            }
            try
            {
                seatIn(userId, room);
            }
            catch (ServiceException exception)
            {
                invite.setStatus(GameInviteStatus.EXPIRED.name());
                mahjongInviteMapper.updateById(invite);
                throw exception;
            }
            invite.setStatus(GameInviteStatus.ACCEPTED.name());
            mahjongInviteMapper.updateById(invite);
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, invite.getInviterId(),
                    UserModifiedEvent.DOMAIN_MAHJONG, roomId,
                    "接受了你的麻将邀请（房间 " + room.getRoomNo() + "）"));
            eventPublisher.publishEvent(new GameInviteEvent(inviteId, roomId, room.getRoomNo(),
                    TYPE_CODE, typeName(), invite.getInviterId(), userId, GameInviteEvent.STATUS_ACCEPTED));
            return buildWaitingOutcome(roomId, "accepted", userId);
        }
    }

    /** 拒绝邀请 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public void rejectInvite(Long userId, Long inviteId)
    {
        requireLogin(userId);
        requireValidId(inviteId, "邀请ID不合法");
        GameInvite invite = mahjongInviteMapper.selectById(inviteId);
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
        mahjongInviteMapper.updateById(invite);
        GameMahjongRoom room = roomMapper.selectById(invite.getRoomId());
        if (room != null)
        {
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, invite.getInviterId(),
                    UserModifiedEvent.DOMAIN_MAHJONG, room.getId(), "拒绝了你的麻将邀请"));
            eventPublisher.publishEvent(new GameInviteEvent(inviteId, room.getId(), room.getRoomNo(),
                    TYPE_CODE, typeName(), invite.getInviterId(), userId, GameInviteEvent.STATUS_REJECTED));
        }
    }

    // ==================== 对局动作 ====================

    /** 玩家动作（REST 备用通道；主通道为 WS mahjong_action 帧） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome act(Long userId, Long roomId, MahjongActionRequest request)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        if (request == null || request.getAction() == null || request.getAction().isBlank())
        {
            throw new ServiceException("缺少动作类型");
        }
        MahjongActionType type;
        try
        {
            type = MahjongActionType.valueOf(request.getAction().strip().toUpperCase());
        }
        catch (IllegalArgumentException exception)
        {
            throw new ServiceException("不支持的动作类型");
        }
        if (type == MahjongActionType.DISCARD && (request.getTile() == null || request.getTile().isBlank()))
        {
            throw new ServiceException("请选择要打出的牌");
        }
        synchronized (lockFor(roomId))
        {
            try
            {
                TxContext tx = beginTx(roomId, userId);
                List<MahjongAudit> audits = engine.act(tx.state, tx.mySeat,
                        new MahjongAction(type, request.getTile() == null ? null : request.getTile().strip(),
                                request.getGangKind()));
                return commitTx(tx, audits, userId, null);
            }
            catch (RuntimeException exception)
            {
                stateCache.remove(roomId);
                throw exception;
            }
        }
    }

    /**
     * 超时/机器人自动动作（定时器触发；无需用户在线）。
     * DRAWN：当前座位为机器人→机器人决策；真人已超时→系统代打；
     * CLAIM：待表态机器人全部表态，真人已超时→过；无事可做返回 null。
     */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome autoAct(Long roomId)
    {
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            try
            {
                GameMahjongRoom room = roomMapper.selectById(roomId);
                if (room == null || !GameMahjongRoom.STATUS_PLAYING.equals(room.getStatus())
                        || room.getDeadline() == null)
                {
                    return null;
                }
                TxContext tx = beginTx(roomId, null);
                List<Integer> pending = MahjongEngine.pendingSeats(tx.state);
                if (pending.isEmpty())
                {
                    // 无待动作现场（异常快照）：丢弃缓存重建，仍无才抛错走断路器
                    stateCache.remove(roomId);
                    tx = beginTx(roomId, null);
                    if (MahjongEngine.pendingSeats(tx.state).isEmpty())
                    {
                        throw new ServiceException("麻将房间无待动作现场（阶段 " + tx.state.getPhase() + "），请重新开局");
                    }
                    pending = MahjongEngine.pendingSeats(tx.state);
                }
                boolean botPending = false;
                boolean humanPending = false;
                for (Integer seat : pending)
                {
                    if (tx.state.player(seat).isBot())
                    {
                        botPending = true;
                    }
                    else
                    {
                        humanPending = true;
                    }
                }
                boolean humanOverdue = humanPending && !room.getDeadline().isAfter(LocalDateTime.now());
                if (!botPending && !humanOverdue)
                {
                    return null;
                }
                List<MahjongAudit> audits = new ArrayList<>();
                if (tx.state.getPhase() == MahjongPhase.DRAWN)
                {
                    int seat = pending.get(0);
                    if (tx.state.player(seat).isBot())
                    {
                        audits.addAll(engine.act(tx.state, seat, MahjongBotBrain.decideTurn(tx.state, seat)));
                    }
                    else
                    {
                        audits.addAll(engine.onTimeout(tx.state));
                    }
                }
                else if (tx.state.getPhase() == MahjongPhase.CLAIM)
                {
                    for (Integer seat : pending)
                    {
                        if (tx.state.getClaim() == null || tx.state.getPhase() != MahjongPhase.CLAIM)
                        {
                            break;
                        }
                        if (tx.state.player(seat).isBot())
                        {
                            audits.addAll(engine.act(tx.state, seat, MahjongBotBrain.decideClaim(tx.state, seat)));
                        }
                    }
                    if (tx.state.getClaim() != null && humanOverdue)
                    {
                        audits.addAll(engine.onTimeout(tx.state));
                    }
                }
                // 机器人先表态时尚无最终动作审计，也要保存表态以便重连。
                if (audits.isEmpty() && !botPending)
                {
                    return null;
                }
                return commitTx(tx, audits, null, null);
            }
            catch (RuntimeException exception)
            {
                stateCache.remove(roomId);
                throw exception;
            }
        }
    }

    /** 连续失败止血：整房流局（ABORTED 不计战绩） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongOutcome abortStuck(Long roomId)
    {
        synchronized (lockFor(roomId))
        {
            GameMahjongRoom room = requireRoom(roomId);
            if (!GameMahjongRoom.STATUS_PLAYING.equals(room.getStatus()))
            {
                return null;
            }
            room.setStatus(GameMahjongRoom.STATUS_ABORTED);
            room.setDeadline(null);
            room.setCurrentSeat(null);
            roomMapper.updateById(room);
            stateCache.remove(roomId);
            publishRoomEvents(room, null, "麻将房间 " + room.getRoomNo() + " 因异常已流局");
            return buildFinishedOutcome(roomId, "aborted", null);
        }
    }

    // ==================== 查询 ====================

    /** 房间详情=我的视角全量快照（断线重连恢复入口；成员可见，终局后全员可见） */
    public MahjongStateVO detail(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        GameMahjongRoom room = requireRoom(roomId);
        GameMahjongSeat mine = seatMapper.selectOne(seatMapper.seatQuery(roomId, userId));
        if (mine == null && !GameMahjongRoom.STATUS_SETTLED.equals(room.getStatus())
                && !GameMahjongRoom.STATUS_ABORTED.equals(room.getStatus())
                && !GameMahjongRoom.STATUS_CANCELED.equals(room.getStatus())
                && !GameMahjongRoom.STATUS_EXPIRED.equals(room.getStatus()))
        {
            throw new ServiceException("你不在该房间内");
        }
        List<GameMahjongSeat> seats = listSeatEntities(roomId);
        List<MahjongSeatVO> seatBases = buildSeatBases(roomId, seats);
        int mySeatNo = mine == null ? -1 : mine.getSeatNo();
        if ((GameMahjongRoom.STATUS_PLAYING.equals(room.getStatus())
                || GameMahjongRoom.STATUS_SETTLED.equals(room.getStatus()))
                && room.getStateJson() != null)
        {
            MahjongGameState state = cachedState(room);
            MahjongStateVO vo = MahjongViewBuilder.forState(roomId, room.getRoomNo(), room.getStatus(), state,
                    seatBases, mySeatNo);
            vo.setMatch(matchOf(room));
            return vo;
        }
        return waitingOrFinishedState(room, seatBases, mySeatNo);
    }

    /** 大厅开放房间 */
    public List<MahjongRoomItemVO> openRooms(Long userId)
    {
        List<MahjongRoomItemVO> rooms = roomMapper.selectOpenRooms(userId);
        fillRooms(rooms, userId);
        return rooms;
    }

    /** 我参与的未结束房间 */
    public List<MahjongRoomItemVO> myActiveRooms(Long userId)
    {
        expireStale();
        List<MahjongRoomItemVO> rooms = roomMapper.selectActiveByUser(userId);
        fillRooms(rooms, userId);
        return rooms;
    }

    /** 我的历史对局（已结算，分页） */
    public GamePageResult<MahjongRoomItemVO> myHistory(Long userId, long pageNum, long pageSize)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<MahjongRoomItemVO> page = roomMapper.selectHistoryPage(new Page<>(safePageNum, safePageSize), userId);
        List<MahjongRoomItemVO> rooms = new ArrayList<>(page.getRecords());
        fillRooms(rooms, userId);
        return new GamePageResult<>(rooms, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 动作审计时间线（进行中脱敏：他人摸牌内容与"过"不外泄） */
    public List<MahjongMoveVO> roomMoves(Long userId, Long roomId)
    {
        requireLogin(userId);
        GameMahjongRoom room = requireRoom(roomId);
        GameMahjongSeat mine = seatMapper.selectOne(seatMapper.seatQuery(roomId, userId));
        boolean member = mine != null;
        boolean ended = !GameMahjongRoom.STATUS_PLAYING.equals(room.getStatus())
                && !GameMahjongRoom.STATUS_WAITING.equals(room.getStatus());
        if (!member && !ended)
        {
            throw new ServiceException("你不在该房间内");
        }
        Integer mySeat = mine == null ? null : mine.getSeatNo();
        Map<Integer, String> names = new HashMap<>();
        seatMapper.selectSeatsWithUser(roomId).forEach(seat -> names.put(seat.getSeatNo(), seat.getNickName()));
        boolean playing = GameMahjongRoom.STATUS_PLAYING.equals(room.getStatus());
        List<MahjongMoveVO> result = new ArrayList<>();
        for (MahjongMoveVO move : moveMapper.selectByRoomAsc(roomId))
        {
            move.setActionLabel(ACTION_LABELS.getOrDefault(move.getAction(), move.getAction()));
            move.setNickName(names.get(move.getSeatNo()));
            if (playing && !Objects.equals(move.getSeatNo(), mySeat))
            {
                if (MahjongEngine.AUDIT_PASS.equals(move.getAction()))
                {
                    continue;
                }
                if (MahjongEngine.AUDIT_DRAW.equals(move.getAction()))
                {
                    move.setDetailJson("{\"redacted\":true}");
                }
            }
            result.add(move);
        }
        return result;
    }

    public GamePageResult<MahjongRoomMessageVO> listRoomMessages(Long userId, Long roomId, long pageNum, long pageSize)
    {
        requireLogin(userId);
        GameMahjongRoom room = requireRoom(roomId);
        GameMahjongSeat mine = seatMapper.selectOne(seatMapper.seatQuery(roomId, userId));
        boolean ended = !GameMahjongRoom.STATUS_PLAYING.equals(room.getStatus())
                && !GameMahjongRoom.STATUS_WAITING.equals(room.getStatus());
        if (mine == null && !ended)
        {
            throw new ServiceException("你不在该房间内");
        }
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<MahjongRoomMessageVO> page = messageMapper.selectRoomPage(new Page<>(safePageNum, safePageSize), roomId);
        return new GamePageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 发送对局内消息 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongRoomMessageVO sendRoomMessage(Long userId, Long roomId, String content)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireMySeat(roomId, userId);
        String text = content == null ? "" : content.strip();
        if (text.isEmpty())
        {
            throw new ServiceException("消息内容不能为空");
        }
        if (text.length() > 500)
        {
            throw new ServiceException("消息内容不能超过500个字符");
        }
        GameMahjongRoomMessage message = new GameMahjongRoomMessage();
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

    /** 再来一局或下一局：全员确认后自动建新房（同规则/座次/房主/机器人）直接开局 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public MahjongRematchVO rematch(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameMahjongRoom room = requireRoom(roomId);
            if (!GameMahjongRoom.STATUS_SETTLED.equals(room.getStatus()))
            {
                throw new ServiceException("对局尚未结束");
            }
            GameMahjongSeat mine = requireMySeat(roomId, userId);
            mine.setRematch(1);
            seatMapper.updateById(mine);
            List<GameMahjongSeat> seats = listSeatEntities(roomId);
            // 机器人不会点确认，真人都确认即可
            seats.stream().filter(item -> item.getIsBot() != null && item.getIsBot() == 1)
                    .forEach(item -> item.setRematch(GameMahjongSeat.FLAG_YES));
            MahjongRematchVO vo = new MahjongRematchVO();
            vo.setRoomId(roomId);
            vo.setAllSeats(seats.stream().map(GameMahjongSeat::getSeatNo).toList());
            vo.setConfirmedSeats(seats.stream()
                    .filter(item -> item.getRematch() != null && item.getRematch() == 1)
                    .map(GameMahjongSeat::getSeatNo).toList());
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
                GameMahjongRoom newRoom = new GameMahjongRoom();
                newRoom.setRoomNo(generateRoomNo());
                newRoom.setGameType(TYPE_CODE);
                newRoom.setOwnerId(room.getOwnerId());
                newRoom.setAccessMode(room.getAccessMode());
                newRoom.setStatus(GameMahjongRoom.STATUS_WAITING);
                newRoom.setRuleJson(room.getRuleJson());
                newRoom.setIncludeHonors(room.getIncludeHonors());
                newRoom.setTurnNo(0);
                newRoom.setStateVersion(0);
                newRoom.setMoveCount(0);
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
                for (GameMahjongSeat seat : seats)
                {
                    insertSeat(newRoom.getId(), seat.getSeatNo(), seat.getUserId(), seat.getIsBot());
                }
                startInternal(userId, newRoom.getId());
                vo.setNewRoomId(newRoom.getId());
            }
            return vo;
        }
    }

    // ==================== 实时层入口 ====================

    public GameMahjongRoom findRoom(Long roomId)
    {
        return roomId == null ? null : roomMapper.selectById(roomId);
    }

    public List<Long> listMemberUserIds(Long roomId)
    {
        return listSeatEntities(roomId).stream()
                .filter(seat -> seat.getIsBot() == null || seat.getIsBot() == 0)
                .map(GameMahjongSeat::getUserId).toList();
    }

    public List<GameMahjongRoom> findRunningRooms()
    {
        return roomMapper.selectRunningRooms();
    }

    /** 按当前快照构建推送结果（不改状态；启动恢复/再来一局跳转用） */
    public MahjongOutcome findOutcomeForPush(Long roomId)
    {
        GameMahjongRoom room = requireRoom(roomId);
        List<GameMahjongSeat> seats = listSeatEntities(roomId);
        List<MahjongSeatVO> seatBases = buildSeatBases(roomId, seats);
        MahjongOutcome outcome = new MahjongOutcome();
        outcome.roomId = roomId;
        outcome.roomNo = room.getRoomNo();
        if ((GameMahjongRoom.STATUS_PLAYING.equals(room.getStatus())
                || GameMahjongRoom.STATUS_SETTLED.equals(room.getStatus())) && room.getStateJson() != null)
        {
            MahjongGameState state = cachedState(room);
            outcome.state = state;
            outcome.deadline = deadlineOf(state);
            for (GameMahjongSeat seat : seats)
            {
                if (seat.getIsBot() != null && seat.getIsBot() == 1)
                {
                    continue;
                }
                outcome.states.put(seat.getUserId(), MahjongViewBuilder.forState(roomId, room.getRoomNo(),
                        room.getStatus(), state, seatBases, seat.getSeatNo()));
                outcome.memberUserIds.add(seat.getUserId());
            }
            GameMatchVO match = matchOf(room);
            outcome.states.values().forEach(item -> item.setMatch(match));
        }
        else
        {
            for (GameMahjongSeat seat : seats)
            {
                if (seat.getIsBot() != null && seat.getIsBot() == 1)
                {
                    continue;
                }
                outcome.states.put(seat.getUserId(), waitingOrFinishedState(room, seatBases, seat.getSeatNo()));
                outcome.memberUserIds.add(seat.getUserId());
            }
        }
        return outcome;
    }

    // ==================== 事务上下文 ====================

    private final class TxContext
    {
        GameMahjongRoom room;

        MahjongGameState state;

        int mySeat = -1;

        List<GameMahjongSeat> seats;

        int baseMoveCount;
    }

    private TxContext beginTx(Long roomId, Long userId)
    {
        GameMahjongRoom room = requireRoom(roomId);
        if (!GameMahjongRoom.STATUS_PLAYING.equals(room.getStatus()) || room.getStateJson() == null)
        {
            throw new ServiceException("对局不在进行中");
        }
        TxContext tx = new TxContext();
        tx.room = room;
        tx.seats = listSeatEntities(roomId);
        tx.baseMoveCount = room.getMoveCount() == null ? 0 : room.getMoveCount();
        CachedState cached = stateCache.get(roomId);
        if (cached != null && cached.version() == room.getStateVersion())
        {
            tx.state = cached.state();
        }
        else
        {
            tx.state = readState(room.getStateJson());
            tx.state.setVersion(room.getStateVersion());
        }
        tx.state.setRandom(new SecureRandom());
        if (userId != null)
        {
            GameMahjongSeat mine = tx.seats.stream()
                    .filter(seat -> Objects.equals(seat.getUserId(), userId)).findFirst().orElse(null);
            if (mine == null)
            {
                throw new ServiceException("你不在该房间内");
            }
            tx.mySeat = mine.getSeatNo();
        }
        return tx;
    }

    /** 事务提交：引擎审计落库 + 快照固化 + 终局结算 + 全员个人快照 */
    private MahjongOutcome commitTx(TxContext tx, List<MahjongAudit> audits, Long actorId, String eventAction)
    {
        MahjongGameState state = tx.state;
        boolean finished = state.isFinished();
        int newVersion = tx.room.getStateVersion() + 1;
        int totalMoves = tx.baseMoveCount + (audits == null ? 0 : audits.size());
        insertAudits(tx.room.getId(), toMoves(tx.room.getId(), tx.baseMoveCount, state, audits, tx.seats));
        if (finished)
        {
            String result = state.getSettlement() != null && state.getSettlement().isDraw()
                    ? GameMahjongRoom.RESULT_DRAW : GameMahjongRoom.RESULT_WIN;
            Integer winnerSeat = state.getSettlement() == null ? null : state.getSettlement().getWinnerSeat();
            if (roomMapper.commitState(tx.room.getId(), GameMahjongRoom.STATUS_PLAYING,
                    tx.room.getStateVersion(), GameMahjongRoom.STATUS_SETTLED, state.getTurnNo(), null,
                    null, null, writeValue(state), totalMoves, result, winnerSeat,
                    LocalDateTime.now(), null) != 1)
            {
                throw new ServiceException("结算失败，房间状态已变化，请刷新");
            }
            if (roomMapper.settleRoom(tx.room.getId(), GameMahjongRoom.STATUS_SETTLED, newVersion,
                    result, winnerSeat, LocalDateTime.now()) != 1)
            {
                throw new ServiceException("结算固化失败，请刷新");
            }
            state.setVersion(newVersion);
            settleSeatsAndStats(tx.room, state, tx.seats);
            stateCache.remove(tx.room.getId());
        }
        else
        {
            if (roomMapper.commitState(tx.room.getId(), GameMahjongRoom.STATUS_PLAYING,
                    tx.room.getStateVersion(), GameMahjongRoom.STATUS_PLAYING, state.getTurnNo(),
                    phaseName(state), currentSeatOf(state), deadlineOf(state), writeValue(state),
                    totalMoves, null, null, null, null) != 1)
            {
                throw new ServiceException("操作失败，请刷新后重试");
            }
            state.setVersion(newVersion);
            stateCache.put(tx.room.getId(), new CachedState(state, newVersion));
        }
        return buildOutcome(tx.room.getId(), eventAction, actorId, state);
    }

    private List<GameMahjongMove> toMoves(Long roomId, int baseMoveCount, MahjongGameState state,
            List<MahjongAudit> audits, List<GameMahjongSeat> seats)
    {
        List<GameMahjongMove> moves = new ArrayList<>();
        if (audits == null)
        {
            return moves;
        }
        Map<Integer, Long> users = new HashMap<>();
        seats.forEach(seat -> users.put(seat.getSeatNo(), seat.getUserId()));
        int moveNo = baseMoveCount;
        for (MahjongAudit item : audits)
        {
            GameMahjongMove move = new GameMahjongMove();
            move.setRoomId(roomId);
            move.setTurnNo(Math.max(1, state.getTurnNo()));
            move.setMoveNo(++moveNo);
            move.setSeatNo(item.seat() >= 0 ? item.seat() : null);
            move.setUserId(item.seat() >= 0 ? users.get(item.seat()) : null);
            move.setAction(item.action());
            move.setDetailJson(item.detailJson());
            move.setAutoFlag(item.auto() ? 1 : 0);
            moves.add(move);
        }
        return moves;
    }

    private void insertAudits(Long roomId, List<GameMahjongMove> moves)
    {
        for (GameMahjongMove move : moves)
        {
            if (moveMapper.insert(move) != 1)
            {
                throw new ServiceException("审计日志写入失败");
            }
        }
    }

    private void settleSeatsAndStats(GameMahjongRoom room, MahjongGameState state, List<GameMahjongSeat> seats)
    {
        List<GameUserStatService.SeatOutcome> outcomes = new ArrayList<>();
        boolean draw = state.getSettlement() != null && state.getSettlement().isDraw();
        for (GameMahjongSeat seat : seats)
        {
            MahjongPlayerState p = state.getPlayers().get(seat.getSeatNo());
            seat.setScore(p.getScore());
            seat.setFanTotal(p.getFanTotal());
            seat.setIsWinner(p.isWinner() ? GameMahjongSeat.FLAG_YES : GameMahjongSeat.FLAG_NO);
            seat.setIsDealer(seat.getSeatNo() == 0 ? GameMahjongSeat.FLAG_YES : GameMahjongSeat.FLAG_NO);
            seatMapper.updateById(seat);
            if (seat.getIsBot() == null || seat.getIsBot() == 0)
            {
                outcomes.add(new GameUserStatService.SeatOutcome(seat.getUserId(), p.isWinner(), draw, false));
            }
        }
        statService.recordOutcomes(TYPE_CODE, outcomes);
        // 终局铃铛（除机器人外全员）
        for (GameMahjongSeat seat : seats)
        {
            if (seat.getIsBot() != null && seat.getIsBot() == 1)
            {
                continue;
            }
            eventPublisher.publishEvent(UserModifiedEvent.of(room.getOwnerId(), seat.getUserId(),
                    UserModifiedEvent.DOMAIN_MAHJONG, room.getId(),
                    "你们的一局红中麻将已结束（房间 " + room.getRoomNo() + "）："
                            + (state.getSettlement() == null ? "" : state.getSettlement().getEndReason())));
        }
    }

    // ==================== 快照构建 ====================

    /** 全员个人快照（动作结果推送） */
    private MahjongOutcome buildOutcome(Long roomId, String eventAction, Long actorId, MahjongGameState state)
    {
        GameMahjongRoom room = requireRoom(roomId);
        List<GameMahjongSeat> seats = listSeatEntities(roomId);
        List<MahjongSeatVO> seatBases = buildSeatBases(roomId, seats);
        MahjongOutcome outcome = new MahjongOutcome();
        outcome.roomId = roomId;
        outcome.roomNo = room.getRoomNo();
        outcome.eventAction = eventAction;
        outcome.actorUserId = actorId;
        outcome.state = state;
        outcome.deadline = deadlineOf(state);
        for (GameMahjongSeat seat : seats)
        {
            if (seat.getIsBot() != null && seat.getIsBot() == 1)
            {
                continue;
            }
            outcome.states.put(seat.getUserId(), MahjongViewBuilder.forState(roomId, room.getRoomNo(),
                    room.getStatus(), state, seatBases, seat.getSeatNo()));
            outcome.memberUserIds.add(seat.getUserId());
        }
        GameMatchVO match = matchOf(room);
        outcome.states.values().forEach(item -> item.setMatch(match));
        if (state.isFinished())
        {
            outcome.over = MahjongViewBuilder.overVo(roomId, room.getRoomNo(), state, null);
        }
        return outcome;
    }

    /** WAITING 房间简版快照（无引擎态） */
    private MahjongOutcome buildWaitingOutcome(Long roomId, String eventAction, Long actorId)
    {
        GameMahjongRoom room = requireRoom(roomId);
        List<MahjongSeatVO> seatBases = buildSeatBases(roomId, listSeatEntities(roomId));
        MahjongOutcome outcome = new MahjongOutcome();
        outcome.roomId = roomId;
        outcome.roomNo = room.getRoomNo();
        outcome.eventAction = eventAction;
        outcome.actorUserId = actorId;
        for (MahjongSeatVO base : seatBases)
        {
            if (Boolean.TRUE.equals(base.getIsBot()))
            {
                continue;
            }
            outcome.states.put(base.getUserId(), waitingOrFinishedState(room, seatBases, base.getSeatNo()));
            outcome.memberUserIds.add(base.getUserId());
        }
        return outcome;
    }

    /** 终态（取消/流局）快照（无引擎态，仅成员列表） */
    private MahjongOutcome buildFinishedOutcome(Long roomId, String eventAction, Long actorId)
    {
        return buildWaitingOutcome(roomId, eventAction, actorId);
    }

    private MahjongStateVO waitingOrFinishedState(GameMahjongRoom room, List<MahjongSeatVO> seatBases, int viewerSeat)
    {
        MahjongStateVO vo = new MahjongStateVO();
        vo.setRoomId(room.getId());
        vo.setRoomNo(room.getRoomNo());
        vo.setGameType(TYPE_CODE);
        vo.setStatus(room.getStatus());
        vo.setRule(readRule(room.getRuleJson()));
        vo.setPoolSize(vo.getRule().poolSize());
        vo.setWallCount(vo.getRule().poolSize());
        vo.setTurnSeat(0);
        vo.setTurnNo(0);
        vo.setServerTime(System.currentTimeMillis());
        vo.setVersion(room.getStateVersion());
        vo.setOwnerId(room.getOwnerId());
        vo.setMatch(matchOf(room));
        vo.setMySeat(viewerSeat);
        vo.setMyTurn(false);
        vo.setClaimOpen(false);
        vo.setClaimPending(new ArrayList<>());
        List<MahjongSeatVO> seats = new ArrayList<>();
        for (MahjongSeatVO base : seatBases)
        {
            MahjongSeatVO seat = new MahjongSeatVO();
            seat.setSeatNo(base.getSeatNo());
            seat.setUserId(base.getUserId());
            seat.setUserName(base.getUserName());
            seat.setNickName(base.getNickName());
            seat.setAvatar(base.getAvatar());
            seat.setIsBot(base.getIsBot());
            seat.setReady(base.getReady());
            seat.setScore(base.getScore());
            seat.setFanTotal(base.getFanTotal());
            seat.setIsWinner(base.getIsWinner());
            seat.setIsDealer(base.getSeatNo() != null && base.getSeatNo() == 0);
            seat.setRematch(base.getRematch());
            seat.setHandCount(0);
            seats.add(seat);
        }
        vo.setSeats(seats);
        return vo;
    }

    /** 多局进度和累计得分，单局房间返回 null */
    private GameMatchVO matchOf(GameMahjongRoom room)
    {
        if (room.getMatchId() == null)
        {
            return null;
        }
        boolean settled = GameMahjongRoom.STATUS_SETTLED.equals(room.getStatus());
        Long nextRoomId = settled ? roomMapper.selectNextRoundRoomId(room.getMatchId(), room.getMatchRound()) : null;
        return GameMatchRounds.view(room.getMatchId(), room.getMatchRounds(), room.getMatchRound(), settled,
                nextRoomId, roomMapper.selectMatchScores(room.getMatchId(), room.getMatchRound()));
    }

    /** 把新房间记为多局对战的首局 */
    private void beginMatch(GameMahjongRoom room, Integer rounds)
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

    private MahjongGameState cachedState(GameMahjongRoom room)
    {
        CachedState cached = stateCache.get(room.getId());
        if (cached != null && cached.version() == room.getStateVersion())
        {
            return cached.state();
        }
        MahjongGameState state = readState(room.getStateJson());
        state.setVersion(room.getStateVersion());
        return state;
    }

    private List<MahjongSeatVO> buildSeatBases(Long roomId, List<GameMahjongSeat> seats)
    {
        List<MahjongSeatVO> withUser = seatMapper.selectSeatsWithUser(roomId);
        Map<Integer, MahjongSeatVO> byNo = new TreeMap<>();
        for (GameMahjongSeat seat : seats)
        {
            MahjongSeatVO base = withUser.stream()
                    .filter(item -> item.getSeatNo() != null && item.getSeatNo().equals(seat.getSeatNo()))
                    .findFirst()
                    .orElseGet(() -> {
                        MahjongSeatVO vo = new MahjongSeatVO();
                        vo.setSeatNo(seat.getSeatNo());
                        vo.setUserId(seat.getUserId());
                        vo.setReady(seat.getReady());
                        vo.setRematch(seat.getRematch());
                        return vo;
                    });
            if (seat.getIsBot() != null && seat.getIsBot() == 1)
            {
                base.setNickName(MahjongViewBuilder.botName(seat.getSeatNo()));
                base.setAvatar(null);
                base.setIsBot(true);
            }
            byNo.put(seat.getSeatNo(), base);
        }
        return new ArrayList<>(byNo.values());
    }

    // ==================== 校验与辅助 ====================

    private void seatIn(Long userId, GameMahjongRoom room)
    {
        if (!GameMahjongRoom.STATUS_WAITING.equals(room.getStatus()))
        {
            throw new ServiceException("房间已开局或已结束，无法加入");
        }
        if (roomMapper.countActiveByUser(userId) >= MAX_ACTIVE_ROOMS
                && seatMapper.selectOne(seatMapper.seatQuery(room.getId(), userId)) == null)
        {
            throw new ServiceException("你参与的未结束麻将房间已达上限（" + MAX_ACTIVE_ROOMS + " 个）");
        }
        List<GameMahjongSeat> seats = listSeatEntities(room.getId());
        if (seats.stream().anyMatch(seat -> Objects.equals(seat.getUserId(), userId)))
        {
            throw new ServiceException("你已在该房间内");
        }
        if (seats.size() >= MahjongEngine.PLAYERS)
        {
            throw new ServiceException("房间已满员");
        }
        insertSeat(room.getId(), freeSeat(seats), userId, 0);
    }

    private static int freeSeat(List<GameMahjongSeat> seats)
    {
        Set<Integer> taken = new HashSet<>();
        seats.forEach(seat -> taken.add(seat.getSeatNo()));
        int freeSeat = 0;
        while (taken.contains(freeSeat))
        {
            freeSeat++;
        }
        return freeSeat;
    }

    private void insertSeat(Long roomId, int seatNo, Long userId, int isBot)
    {
        GameMahjongSeat seat = new GameMahjongSeat();
        seat.setRoomId(roomId);
        seat.setSeatNo(seatNo);
        seat.setUserId(userId);
        seat.setIsBot(isBot);
        seat.setBotLevel(isBot == 1 ? "SIMPLE" : null);
        seat.setReady(isBot == 1 ? GameMahjongSeat.FLAG_YES : GameMahjongSeat.FLAG_NO);
        seat.setIsWinner(GameMahjongSeat.FLAG_NO);
        seat.setIsDealer(seatNo == 0 ? GameMahjongSeat.FLAG_YES : GameMahjongSeat.FLAG_NO);
        seat.setRematch(GameMahjongSeat.FLAG_NO);
        if (seatMapper.insert(seat) != 1)
        {
            throw new ServiceException("入座失败，请稍后重试");
        }
    }

    /** 机器人虚拟 ID（座位号取负，全局唯一性与 (room_id,user_id) 唯一键均满足） */
    public static long botVirtualId(int seatNo)
    {
        return -(seatNo + 1L);
    }

    private void fillRooms(List<MahjongRoomItemVO> rooms, Long userId)
    {
        if (rooms.isEmpty())
        {
            return;
        }
        List<MahjongSeatVO> seats = seatMapper.selectSeatsWithUserBatch(
                rooms.stream().map(MahjongRoomItemVO::getRoomId).toList());
        Map<Long, List<MahjongSeatVO>> byRoom = new HashMap<>();
        for (MahjongSeatVO seat : seats)
        {
            if (Boolean.TRUE.equals(seat.getIsBot()))
            {
                seat.setNickName(MahjongViewBuilder.botName(seat.getSeatNo() == null ? 0 : seat.getSeatNo()));
                seat.setAvatar(null);
            }
            byRoom.computeIfAbsent(seat.getRoomId(), key -> new ArrayList<>()).add(seat);
        }
        for (MahjongRoomItemVO room : rooms)
        {
            room.setGameType(TYPE_CODE);
            room.setSeats(byRoom.getOrDefault(room.getRoomId(), List.of()));
            MahjongRuleConfig rule = readRule(room.getRuleJson());
            room.setRule(rule);
            room.setPoolSize(rule.poolSize());
            room.setRuleSummary(rule.summary());
            if (room.getResult() != null)
            {
                room.setResultLabel(GameMahjongRoom.RESULT_DRAW.equals(room.getResult()) ? "流局" : "有人胡牌");
            }
            MahjongSeatVO mine = room.getSeats().stream()
                    .filter(seat -> userId.equals(seat.getUserId())).findFirst().orElse(null);
            room.setMySeat(mine == null ? -1 : mine.getSeatNo());
            room.setMyWinner(mine != null && mine.getIsWinner() != null && mine.getIsWinner() == 1);
            room.setMyScore(mine == null ? null : mine.getScore());
        }
    }

    private GameMahjongRoom requireRoom(Long roomId)
    {
        GameMahjongRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            throw new ServiceException("房间不存在");
        }
        return room;
    }

    private GameMahjongSeat requireMySeat(Long roomId, Long userId)
    {
        GameMahjongSeat seat = seatMapper.selectOne(seatMapper.seatQuery(roomId, userId));
        if (seat == null)
        {
            throw new ServiceException("你不在该房间内");
        }
        return seat;
    }

    private List<GameMahjongSeat> listSeatEntities(Long roomId)
    {
        return seatMapper.selectList(new LambdaQueryWrapper<GameMahjongSeat>()
                .eq(GameMahjongSeat::getRoomId, roomId).orderByAsc(GameMahjongSeat::getSeatNo));
    }

    private void requireTypeEnabled()
    {
        GameType type = typeMapper.selectById(TYPE_CODE);
        if (type == null || type.getEnabled() == null || type.getEnabled() != 1)
        {
            throw new ServiceException("红中麻将暂未开放");
        }
    }

    private String typeName()
    {
        GameType type = typeMapper.selectById(TYPE_CODE);
        return type == null ? "红中麻将" : type.getName();
    }

    private void cancelPendingInvites(Long roomId)
    {
        List<Long> inviteeIds = mahjongInviteMapper.selectPendingInviteeIds(roomId);
        if (inviteeIds.isEmpty())
        {
            return;
        }
        mahjongInviteMapper.cancelPendingByRoom(roomId);
        GameMahjongRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            return;
        }
        for (Long inviteeId : inviteeIds)
        {
            List<GameInvite> invites = mahjongInviteMapper.selectList(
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

    private void publishRoomEvents(GameMahjongRoom room, Long actorId, String text)
    {
        for (GameMahjongSeat seat : listSeatEntities(room.getId()))
        {
            if (Objects.equals(seat.getUserId(), actorId) || (seat.getIsBot() != null && seat.getIsBot() == 1))
            {
                continue;
            }
            eventPublisher.publishEvent(UserModifiedEvent.of(actorId, seat.getUserId(),
                    UserModifiedEvent.DOMAIN_MAHJONG, room.getId(), text));
        }
    }

    private void expireStale()
    {
        roomMapper.expireStaleRooms(LocalDateTime.now().minusHours(STALE_ROOM_HOURS));
    }

    private String generateRoomNo()
    {
        LocalDateTime now = LocalDateTime.now();
        String stamp = String.format("%02d%02d%02d%02d%02d%02d",
                now.getYear() % 100, now.getMonthValue(), now.getDayOfMonth(),
                now.getHour(), now.getMinute(), now.getSecond());
        String random = Integer.toString(ThreadLocalRandom.current().nextInt(0, 36 * 36 * 36 * 36), 36);
        return "M" + stamp + String.format("%4s", random).replace(' ', '0').toUpperCase();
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

    // ==================== 序列化 ====================

    private String writeValue(MahjongGameState state)
    {
        try
        {
            return objectMapper.writeValueAsString(state);
        }
        catch (Exception exception)
        {
            throw new ServiceException("状态序列化失败");
        }
    }

    private MahjongGameState readState(String json)
    {
        try
        {
            MahjongGameState state = objectMapper.readValue(json, MahjongGameState.class);
            state.getRule().normalize();
            return state;
        }
        catch (Exception exception)
        {
            log.error("麻将状态快照反序列化失败：{}", exception.getMessage());
            throw new ServiceException("对局状态恢复失败，请联系管理员");
        }
    }

    private String writeRule(MahjongRuleConfig rule)
    {
        try
        {
            return objectMapper.writeValueAsString(rule);
        }
        catch (Exception exception)
        {
            throw new ServiceException("规则序列化失败");
        }
    }

    private MahjongRuleConfig readRule(String json)
    {
        if (json == null || json.isBlank())
        {
            return MahjongRuleConfig.defaults();
        }
        try
        {
            return objectMapper.readValue(json, MahjongRuleConfig.class).normalize();
        }
        catch (Exception exception)
        {
            log.warn("麻将规则反序列化失败，回落默认：{}", exception.getMessage());
            return MahjongRuleConfig.defaults();
        }
    }

    private String phaseName(MahjongGameState state)
    {
        return state.getPhase() == null || state.isFinished() ? null : state.getPhase().name();
    }

    private Integer currentSeatOf(MahjongGameState state)
    {
        return MahjongEngine.pendingSeat(state);
    }

    private LocalDateTime deadlineOf(MahjongGameState state)
    {
        if (state == null || state.getDeadline() <= 0)
        {
            return null;
        }
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(state.getDeadline()), ZoneId.systemDefault());
    }
}
