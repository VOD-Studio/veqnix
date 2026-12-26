package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.dto.WerewolfActionRequest;
import com.lxq.cloud.module.game.dto.WerewolfCreateRoomRequest;
import com.lxq.cloud.module.game.entity.GameInvite;
import com.lxq.cloud.module.game.entity.GameWerewolfMove;
import com.lxq.cloud.module.game.entity.GameWerewolfRoom;
import com.lxq.cloud.module.game.entity.GameWerewolfRoomMessage;
import com.lxq.cloud.module.game.entity.GameWerewolfSeat;
import com.lxq.cloud.module.game.entity.GameType;
import com.lxq.cloud.module.game.enums.GameInviteStatus;
import com.lxq.cloud.module.game.mapper.GameInviteMapper;
import com.lxq.cloud.module.game.mapper.GameWerewolfMoveMapper;
import com.lxq.cloud.module.game.mapper.GameWerewolfRoomMapper;
import com.lxq.cloud.module.game.mapper.GameWerewolfRoomMessageMapper;
import com.lxq.cloud.module.game.mapper.GameWerewolfSeatMapper;
import com.lxq.cloud.module.game.mapper.GameTypeMapper;
import com.lxq.cloud.module.game.mapper.WerewolfInviteMapper;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfAction;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfAudit;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfBotBrain;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfEngine;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfGameState;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfSeatInit;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfStart;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfPlayerState;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfRuleConfig;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfViewBuilder;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfActionType;
import com.lxq.cloud.module.game.werewolf.enums.WerewolfPhase;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.WerewolfInviteVO;
import com.lxq.cloud.module.game.vo.WerewolfMoveVO;
import com.lxq.cloud.module.game.vo.WerewolfRematchVO;
import com.lxq.cloud.module.game.vo.WerewolfRoomItemVO;
import com.lxq.cloud.module.game.vo.WerewolfRoomMessageVO;
import com.lxq.cloud.module.game.vo.WerewolfSeatVO;
import com.lxq.cloud.module.game.vo.WerewolfStateVO;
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
 * 狼人杀房间服务（创建/按号加入/准备/机器人/开局/动作/超时/结算/再来一局/大厅/历史）。
 *
 * <p>状态管理：内存权威 WerewolfGameState（房间条带锁内变更）+ 全量快照 JSON 落库
 * （game_werewolf_room.state_json，条件 UPDATE 乐观锁）+ game_werewolf_move 审计日志。
 * 引擎输出按人脱敏快照（WerewolfViewBuilder）推送给全员，断线重连走 REST 详情同源。
 *
 * <p>缓存纪律（牛马杀 2026-09-17 事故教训）：引擎在缓存态上就地修改，事务回滚不回滚缓存——
 * 任何异常（含合法校验拒绝）都必须丢弃缓存，否则内存态与 DB 快照分叉。
 *
 * <p>结算固化：座位冗余列（role/death_day/death_cause/is_winner）+ game_user_stat 累计（仅真人）
 * + 终局通知（DOMAIN_WEREWOLF 铃铛）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WerewolfRoomService
{
    public static final String TYPE_CODE = "werewolf";

    /** 单人同时参与的未结束狼人杀房间上限（防刷房） */
    private static final int MAX_ACTIVE_ROOMS = 3;

    /** 邀请有效期（分钟） */
    private static final int INVITE_TTL_MINUTES = 5;

    /** 未开局房间的惰性过期时长（小时） */
    private static final int STALE_ROOM_HOURS = 24;

    private static final int MAX_PAGE_SIZE = 50;

    private static final Map<String, String> ACTION_LABELS = Map.ofEntries(
            Map.entry(WerewolfEngine.AUDIT_START, "开局"),
            Map.entry(WerewolfEngine.AUDIT_GUARD, "守卫守护"),
            Map.entry(WerewolfEngine.AUDIT_WOLF_KILL, "狼人袭击"),
            Map.entry(WerewolfEngine.AUDIT_WOLF_CHAT, "狼频道"),
            Map.entry(WerewolfEngine.AUDIT_SEER, "预言家查验"),
            Map.entry(WerewolfEngine.AUDIT_WITCH_SAVE, "女巫·解药"),
            Map.entry(WerewolfEngine.AUDIT_WITCH_POISON, "女巫·毒药"),
            Map.entry(WerewolfEngine.AUDIT_WITCH_SKIP, "女巫·不用药"),
            Map.entry(WerewolfEngine.AUDIT_DAWN, "天亮"),
            Map.entry(WerewolfEngine.AUDIT_SPEECH, "发言"),
            Map.entry(WerewolfEngine.AUDIT_VOTE, "投票"),
            Map.entry(WerewolfEngine.AUDIT_EXILE, "放逐出局"),
            Map.entry(WerewolfEngine.AUDIT_EXILE_TIE, "平票"),
            Map.entry(WerewolfEngine.AUDIT_HUNT, "猎人开枪"),
            Map.entry(WerewolfEngine.AUDIT_SETTLE, "结算"));

    private final GameWerewolfRoomMapper roomMapper;

    private final GameWerewolfSeatMapper seatMapper;

    private final GameWerewolfMoveMapper moveMapper;

    private final GameWerewolfRoomMessageMapper messageMapper;

    private final WerewolfInviteMapper werewolfInviteMapper;

    private final GameInviteMapper inviteMapper;

    private final GameTypeMapper typeMapper;

    private final GameUserStatService statService;

    private final GameRoomAccessService accessService;

    private final ObjectMapper objectMapper;

    private final ApplicationEventPublisher eventPublisher;

    /** 房间条带锁（roomId 哈希取槽）：串行化同房间的入座/动作/超时/机器人 */
    private final Object[] roomLocks = createLocks();

    /** 内存态缓存（roomId → 引擎态；version 与 room.state_version 一致才可用） */
    private final Map<Long, CachedState> stateCache = new ConcurrentHashMap<>();

    private record CachedState(WerewolfGameState state, int version)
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
    public static class WerewolfOutcome
    {
        public Long roomId;

        public String roomNo;

        /** 接收者 userId → 个人脱敏快照 */
        public Map<Long, WerewolfStateVO> states = new LinkedHashMap<>();

        /** 人类成员 ID（推送目标） */
        public List<Long> memberUserIds = new ArrayList<>();

        public LocalDateTime deadline;

        public String eventAction;

        public Long actorUserId;

        /** 终局明细（结算推送用） */
        public com.lxq.cloud.module.game.vo.WerewolfOverVO over;

        /** 引擎态（实时层判断是否调度机器人） */
        public WerewolfGameState state;
    }

    // ==================== 房间生命周期 ====================

    /** 创建房间（WAITING；创建者即 0 号座位=房主；withBots=true 机器人补满并直接开局） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfOutcome createRoom(Long userId, WerewolfCreateRoomRequest request)
    {
        requireLogin(userId);
        WerewolfRuleConfig rule = request == null || request.getRule() == null
                ? WerewolfRuleConfig.defaults() : request.getRule();
        rule.normalize();
        requireTypeEnabled();
        if (roomMapper.countActiveByUser(userId) >= MAX_ACTIVE_ROOMS)
        {
            throw new ServiceException("你参与的未结束狼人杀房间已达上限（" + MAX_ACTIVE_ROOMS + " 个）");
        }
        GameWerewolfRoom room = new GameWerewolfRoom();
        room.setRoomNo(generateRoomNo());
        room.setGameType(TYPE_CODE);
        room.setOwnerId(userId);
        room.setAccessMode(GameRoomAccessService.normalize(request == null ? null : request.getAccessMode()));
        room.setStatus(GameWerewolfRoom.STATUS_WAITING);
        room.setRuleJson(writeRule(rule));
        room.setPlayerCount(rule.getPlayerCount());
        room.setDayNo(0);
        room.setStateVersion(0);
        room.setMoveCount(0);
        if (roomMapper.insert(room) != 1)
        {
            throw new ServiceException("创建房间失败，请稍后重试");
        }
        insertSeat(room.getId(), 0, userId, 0);
        boolean withBots = request != null && Boolean.TRUE.equals(request.getWithBots());
        if (withBots)
        {
            for (int seatNo = 1; seatNo < rule.getPlayerCount(); seatNo++)
            {
                insertSeat(room.getId(), seatNo, botVirtualId(seatNo), 1);
            }
        }
        WerewolfOutcome outcome = buildWaitingOutcome(room.getId(), "created", userId);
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
        GameWerewolfRoom room = requireRoom(roomId);
        if (!GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus())) throw new ServiceException("房间当前不可转换");
        seatMapper.delete(new LambdaQueryWrapper<GameWerewolfSeat>().eq(GameWerewolfSeat::getRoomId, roomId));
        room.setOwnerId(-2L);
        roomMapper.updateById(room);
    }

    public void expireBotOpenRooms(LocalDateTime cutoff)
    {
        roomMapper.selectList(new LambdaQueryWrapper<GameWerewolfRoom>().eq(GameWerewolfRoom::getOwnerId, -2L)
                .eq(GameWerewolfRoom::getStatus, GameWerewolfRoom.STATUS_WAITING).lt(GameWerewolfRoom::getCreateTime, cutoff))
                .forEach(room -> { room.setStatus(GameWerewolfRoom.STATUS_EXPIRED); roomMapper.updateById(room); });
    }

    /** 按房间号加入（WAITING 且未满员） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfOutcome joinByNo(Long userId, String roomNo)
    {
        requireLogin(userId);
        if (roomNo == null || roomNo.isBlank())
        {
            throw new ServiceException("请输入房间号");
        }
        GameWerewolfRoom room = roomMapper.selectOne(new LambdaQueryWrapper<GameWerewolfRoom>()
                .eq(GameWerewolfRoom::getRoomNo, roomNo.strip().toUpperCase()));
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
    public WerewolfOutcome joinRoom(Long userId, Long roomId)
    {
        return joinRoom(userId, roomId, false);
    }

    /** 通过群聊游戏卡片加入时视为持有房间链接，跳过好友/房号模式限制。 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfOutcome joinRoom(Long userId, Long roomId, boolean viaLink)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameWerewolfRoom room = requireRoom(roomId);
            if (Objects.equals(room.getOwnerId(), -2L)) { room.setOwnerId(userId); roomMapper.updateById(room); }
            if (!viaLink) accessService.requireAllowed(room.getAccessMode(), room.getOwnerId(), userId, false);
            seatIn(userId, room);
            return buildWaitingOutcome(roomId, "joined", userId);
        }
    }

    /** 准备/取消准备（仅展示：满员房主即可开始，不强制全员准备） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfOutcome ready(Long userId, Long roomId, boolean ready)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameWerewolfRoom room = requireRoom(roomId);
            if (!GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始，无需准备");
            }
            GameWerewolfSeat seat = requireMySeat(roomId, userId);
            if (Objects.equals(room.getOwnerId(), userId))
            {
                return buildWaitingOutcome(roomId, null, userId);
            }
            seat.setReady(ready ? GameWerewolfSeat.FLAG_YES : GameWerewolfSeat.FLAG_NO);
            seatMapper.updateById(seat);
            return buildWaitingOutcome(roomId, "ready", userId);
        }
    }

    /** 房主加机器人（WAITING 期；补到满员为止） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfOutcome addBot(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameWerewolfRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以添加机器人");
            }
            if (!GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始，无法添加机器人");
            }
            List<GameWerewolfSeat> seats = listSeatEntities(roomId);
            if (seats.size() >= room.getPlayerCount())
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
    public WerewolfOutcome removeBot(Long userId, Long roomId, Integer seatNo)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameWerewolfRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以移除机器人");
            }
            if (!GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始，无法移除机器人");
            }
            GameWerewolfSeat seat = seatMapper.selectOne(seatMapper.seatQuery(roomId, null)
                    .eq(GameWerewolfSeat::getSeatNo, seatNo));
            if (seat == null || seat.getIsBot() == null || seat.getIsBot() != 1)
            {
                throw new ServiceException("该座位不是机器人");
            }
            seatMapper.deleteById(seat.getId());
            return buildWaitingOutcome(roomId, "bot_removed", userId);
        }
    }

    /** 房主开始游戏（WAITING；须满板子人数，准备标记仅展示） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfOutcome startGame(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameWerewolfRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以开始游戏");
            }
            if (!GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始或已结束");
            }
            return startInternal(userId, roomId);
        }
    }

    /** 开局内部实现（锁内调用）：随机分配身份并生成第一夜快照。 */
    private WerewolfOutcome startInternal(Long userId, Long roomId)
    {
        GameWerewolfRoom room = requireRoom(roomId);
        List<GameWerewolfSeat> seats = listSeatEntities(roomId);
        WerewolfRuleConfig rule = readRule(room.getRuleJson());
        if (seats.size() != rule.getPlayerCount())
        {
            throw new ServiceException("狼人杀需要 " + rule.getPlayerCount() + " 名玩家（当前 " + seats.size() + " 人）");
        }
        Map<Integer, String> names = new HashMap<>();
        for (WerewolfSeatVO base : buildSeatBases(roomId, seats))
        {
            names.put(base.getSeatNo(), base.getNickName());
        }
        List<WerewolfSeatInit> inits = seats.stream()
                .map(seat -> new WerewolfSeatInit(seat.getUserId(),
                        seat.getIsBot() != null && seat.getIsBot() == 1,
                        names.get(seat.getSeatNo()) != null ? names.get(seat.getSeatNo())
                                : WerewolfViewBuilder.botName(seat.getSeatNo())))
                .toList();
        WerewolfStart start = WerewolfEngine.newGame(roomId, inits, rule, new SecureRandom());
        WerewolfGameState state = start.state();
        int totalMoves = start.audits().size();
        if (roomMapper.commitState(room.getId(), GameWerewolfRoom.STATUS_WAITING, 0,
                GameWerewolfRoom.STATUS_PLAYING, state.getDayNo(), phaseName(state),
                currentSeatOf(state), deadlineOf(state), writeValue(state), totalMoves,
                null, null, LocalDateTime.now()) != 1)
        {
            throw new ServiceException("开局失败，房间状态已变化，请刷新");
        }
        state.setVersion(1);
        stateCache.put(roomId, new CachedState(state, 1));
        insertAudits(roomId, toMoves(roomId, 0, state, start.audits(), seats));
        werewolfInviteMapper.cancelPendingByRoom(roomId);
        return buildOutcome(room.getId(), "started", userId, state, room.getOwnerId());
    }

    /**
     * 退出房间：WAITING 成员退出=释放座位（房主退出=解散房间）；
     * PLAYING 成员退出=整房流局（ABORTED 不计战绩）。
     */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfOutcome leaveRoom(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameWerewolfRoom room = requireRoom(roomId);
            GameWerewolfSeat seat = requireMySeat(roomId, userId);
            if (GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                if (Objects.equals(room.getOwnerId(), userId))
                {
                    return cancelInternal(room, userId);
                }
                seatMapper.deleteById(seat.getId());
                return buildWaitingOutcome(roomId, "left", userId);
            }
            if (GameWerewolfRoom.STATUS_PLAYING.equals(room.getStatus()))
            {
                cancelPendingInvites(roomId);
                room.setStatus(GameWerewolfRoom.STATUS_ABORTED);
                room.setDeadline(null);
                room.setCurrentSeat(null);
                roomMapper.updateById(room);
                stateCache.remove(roomId);
                publishRoomEvents(room, userId, "狼人杀房间 " + room.getRoomNo() + " 因成员退出已流局");
                return buildFinishedOutcome(roomId, "aborted", userId);
            }
            throw new ServiceException("对局已结束，无需退出");
        }
    }

    /** 房主取消未开局房间（关联待响应邀请一并取消） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfOutcome cancelRoom(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameWerewolfRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以取消房间");
            }
            if (!GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始或已结束，无法取消");
            }
            return cancelInternal(room, userId);
        }
    }

    private WerewolfOutcome cancelInternal(GameWerewolfRoom room, Long actorId)
    {
        cancelPendingInvites(room.getId());
        room.setStatus(GameWerewolfRoom.STATUS_CANCELED);
        roomMapper.updateById(room);
        publishRoomEvents(room, actorId, "房主解散了狼人杀房间 " + room.getRoomNo());
        return buildFinishedOutcome(room.getId(), "canceled", actorId);
    }

    // ==================== 邀请（复用 game_invite） ====================

    /** 邀请好友入座 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfInviteVO invite(Long userId, Long roomId, Long inviteeId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireValidId(inviteeId, "受邀用户ID不合法");
        synchronized (lockFor(roomId))
        {
            GameWerewolfRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以发送邀请");
            }
            if (!GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("房间已开局或已结束，无法邀请");
            }
            if (Objects.equals(inviteeId, userId))
            {
                throw new ServiceException("不能邀请自己");
            }
            if (werewolfInviteMapper.selectAvailableUserId(inviteeId) == null)
            {
                throw new ServiceException("受邀用户不存在或不可用");
            }
            if (seatMapper.selectOne(seatMapper.seatQuery(roomId, inviteeId)) != null)
            {
                throw new ServiceException("对方已在房间内");
            }
            inviteMapper.expireStaleInvites();
            if (werewolfInviteMapper.selectPendingId(roomId, inviteeId) != null)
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
            if (werewolfInviteMapper.insert(invite) != 1)
            {
                throw new ServiceException("发送邀请失败，请稍后重试");
            }
            WerewolfRuleConfig rule = readRule(room.getRuleJson());
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, inviteeId,
                    UserModifiedEvent.DOMAIN_WEREWOLF_INVITE, invite.getId(),
                    "邀请你加入狼人杀房间 " + room.getRoomNo() + "（" + rule.summary() + "）"));
            eventPublisher.publishEvent(new GameInviteEvent(invite.getId(), roomId, room.getRoomNo(),
                    TYPE_CODE, typeName(), userId, inviteeId, GameInviteEvent.STATUS_PENDING));
            WerewolfInviteVO fresh = werewolfInviteMapper.selectWerewolfPendingByInvitee(inviteeId).stream()
                    .filter(item -> Objects.equals(item.getId(), invite.getId()))
                    .findFirst().orElse(null);
            if (fresh != null)
            {
                fresh.setGameName(typeName());
            }
            return fresh;
        }
    }

    /** 我的待响应狼人杀邀请 */
    public List<WerewolfInviteVO> pendingInvites(Long userId)
    {
        requireLogin(userId);
        inviteMapper.expireStaleInvites();
        expireStale();
        return werewolfInviteMapper.selectWerewolfPendingByInvitee(userId).stream()
                .peek(invite -> invite.setGameName(typeName())).toList();
    }

    /** 接受邀请=入座 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfOutcome acceptInvite(Long userId, Long inviteId)
    {
        requireLogin(userId);
        requireValidId(inviteId, "邀请ID不合法");
        inviteMapper.expireStaleInvites();
        GameInvite invite = werewolfInviteMapper.selectById(inviteId);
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
            GameWerewolfRoom room = requireRoom(roomId);
            if (!GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                invite.setStatus(GameInviteStatus.EXPIRED.name());
                werewolfInviteMapper.updateById(invite);
                throw new ServiceException("房间已开局，邀请失效");
            }
            try
            {
                seatIn(userId, room);
            }
            catch (ServiceException exception)
            {
                invite.setStatus(GameInviteStatus.EXPIRED.name());
                werewolfInviteMapper.updateById(invite);
                throw exception;
            }
            invite.setStatus(GameInviteStatus.ACCEPTED.name());
            werewolfInviteMapper.updateById(invite);
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, invite.getInviterId(),
                    UserModifiedEvent.DOMAIN_WEREWOLF, roomId,
                    "接受了你的狼人杀邀请（房间 " + room.getRoomNo() + "）"));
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
        GameInvite invite = werewolfInviteMapper.selectById(inviteId);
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
        werewolfInviteMapper.updateById(invite);
        GameWerewolfRoom room = roomMapper.selectById(invite.getRoomId());
        if (room != null)
        {
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, invite.getInviterId(),
                    UserModifiedEvent.DOMAIN_WEREWOLF, room.getId(), "拒绝了你的狼人杀邀请"));
            eventPublisher.publishEvent(new GameInviteEvent(inviteId, room.getId(), room.getRoomNo(),
                    TYPE_CODE, typeName(), invite.getInviterId(), userId, GameInviteEvent.STATUS_REJECTED));
        }
    }

    // ==================== 对局动作 ====================

    /** 玩家动作（REST 备用通道；主通道为 WS werewolf_action 帧） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfOutcome act(Long userId, Long roomId, WerewolfActionRequest request)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        if (request == null || request.getAction() == null || request.getAction().isBlank())
        {
            throw new ServiceException("缺少动作类型");
        }
        WerewolfActionType type;
        try
        {
            type = WerewolfActionType.valueOf(request.getAction().strip().toUpperCase());
        }
        catch (IllegalArgumentException exception)
        {
            throw new ServiceException("不支持的动作类型");
        }
        synchronized (lockFor(roomId))
        {
            try
            {
                TxContext tx = beginTx(roomId, userId);
                List<WerewolfAudit> audits = WerewolfEngine.act(tx.state, tx.mySeat,
                        new WerewolfAction(type, request.getTarget(), request.getText()));
                return commitTx(tx, audits, userId, null, roomOwnerId(roomId));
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
    public WerewolfOutcome autoAct(Long roomId)
    {
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            try
            {
                GameWerewolfRoom room = roomMapper.selectById(roomId);
                if (room == null || !GameWerewolfRoom.STATUS_PLAYING.equals(room.getStatus())
                        || room.getDeadline() == null)
                {
                    return null;
                }
                TxContext tx = beginTx(roomId, null);
                if (WerewolfEngine.pendingSeats(tx.state).isEmpty())
                {
                    // 无待动作现场（异常快照）：丢弃缓存重建，仍无才抛错走断路器
                    stateCache.remove(roomId);
                    tx = beginTx(roomId, null);
                    if (WerewolfEngine.pendingSeats(tx.state).isEmpty())
                    {
                        throw new ServiceException("狼人杀房间无待动作现场（阶段 " + tx.state.getPhase() + "）");
                    }
                }
                boolean expired = !room.getDeadline().isAfter(LocalDateTime.now());
                List<WerewolfAudit> audits = WerewolfEngine.onTimer(tx.state, expired);
                if (audits.isEmpty())
                {
                    return null;
                }
                return commitTx(tx, audits, null, null, roomOwnerId(roomId));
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
    public WerewolfOutcome abortStuck(Long roomId)
    {
        synchronized (lockFor(roomId))
        {
            GameWerewolfRoom room = requireRoom(roomId);
            if (!GameWerewolfRoom.STATUS_PLAYING.equals(room.getStatus()))
            {
                return null;
            }
            room.setStatus(GameWerewolfRoom.STATUS_ABORTED);
            room.setDeadline(null);
            room.setCurrentSeat(null);
            roomMapper.updateById(room);
            stateCache.remove(roomId);
            publishRoomEvents(room, null, "狼人杀房间 " + room.getRoomNo() + " 因异常已流局");
            return buildFinishedOutcome(roomId, "aborted", null);
        }
    }

    // ==================== 查询 ====================

    /** 房间详情=我的视角全量快照（断线重连恢复入口；成员可见，终局后全员可见） */
    public WerewolfStateVO detail(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        GameWerewolfRoom room = requireRoom(roomId);
        GameWerewolfSeat mine = seatMapper.selectOne(seatMapper.seatQuery(roomId, userId));
        if (mine == null && !GameWerewolfRoom.STATUS_SETTLED.equals(room.getStatus())
                && !GameWerewolfRoom.STATUS_ABORTED.equals(room.getStatus())
                && !GameWerewolfRoom.STATUS_CANCELED.equals(room.getStatus())
                && !GameWerewolfRoom.STATUS_EXPIRED.equals(room.getStatus()))
        {
            throw new ServiceException("你不在该房间内");
        }
        List<GameWerewolfSeat> seats = listSeatEntities(roomId);
        List<WerewolfSeatVO> seatBases = buildSeatBases(roomId, seats);
        int mySeatNo = mine == null ? -1 : mine.getSeatNo();
        if ((GameWerewolfRoom.STATUS_PLAYING.equals(room.getStatus())
                || GameWerewolfRoom.STATUS_SETTLED.equals(room.getStatus()))
                && room.getStateJson() != null)
        {
            WerewolfGameState state = cachedState(room);
            return WerewolfViewBuilder.forState(roomId, room.getRoomNo(), room.getStatus(), state, seatBases, mySeatNo, room.getOwnerId());
        }
        return waitingOrFinishedState(room, seatBases, mySeatNo);
    }

    /** 大厅开放房间 */
    public List<WerewolfRoomItemVO> openRooms(Long userId)
    {
        List<WerewolfRoomItemVO> rooms = roomMapper.selectOpenRooms(userId);
        fillRooms(rooms, userId);
        return rooms;
    }

    /** 我参与的未结束房间 */
    public List<WerewolfRoomItemVO> myActiveRooms(Long userId)
    {
        expireStale();
        List<WerewolfRoomItemVO> rooms = roomMapper.selectActiveByUser(userId);
        fillRooms(rooms, userId);
        return rooms;
    }

    /** 我的历史对局（已结算，分页） */
    public GamePageResult<WerewolfRoomItemVO> myHistory(Long userId, long pageNum, long pageSize)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<WerewolfRoomItemVO> page = roomMapper.selectHistoryPage(new Page<>(safePageNum, safePageSize), userId);
        List<WerewolfRoomItemVO> rooms = new ArrayList<>(page.getRecords());
        fillRooms(rooms, userId);
        return new GamePageResult<>(rooms, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 对局未结算时隐藏其他玩家的夜间行动、投票与死因。 */
    public List<WerewolfMoveVO> roomMoves(Long userId, Long roomId)
    {
        requireLogin(userId);
        GameWerewolfRoom room = requireRoom(roomId);
        GameWerewolfSeat mine = seatMapper.selectOne(seatMapper.seatQuery(roomId, userId));
        boolean member = mine != null;
        boolean ended = !GameWerewolfRoom.STATUS_PLAYING.equals(room.getStatus())
                && !GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus());
        if (!member && !ended)
        {
            throw new ServiceException("你不在该房间内");
        }
        Integer mySeat = mine == null ? null : mine.getSeatNo();
        Map<Integer, String> names = new HashMap<>();
        seatMapper.selectSeatsWithUser(roomId).forEach(seat -> names.put(seat.getSeatNo(), seat.getNickName()));
        boolean finished = GameWerewolfRoom.STATUS_SETTLED.equals(room.getStatus());
        List<WerewolfMoveVO> result = new ArrayList<>();
        for (WerewolfMoveVO move : moveMapper.selectByRoomAsc(roomId))
        {
            if (WerewolfEngine.AUDIT_WOLF_CHAT.equals(move.getAction()))
            {
                continue;
            }
            move.setActionLabel(ACTION_LABELS.getOrDefault(move.getAction(), move.getAction()));
            move.setNickName(names.get(move.getSeatNo()));
            if (!finished)
            {
                redactMoveFor(move, mySeat);
            }
            result.add(move);
        }
        return result;
    }

    /** 仅隐藏详情仍会通过座位和昵称暴露角色。系统的天亮记录也含死因。 */
    static void redactMoveFor(WerewolfMoveVO move, Integer viewerSeat)
    {
        String action = move.getAction();
        boolean sensitive = WerewolfEngine.AUDIT_GUARD.equals(action)
                || WerewolfEngine.AUDIT_WOLF_KILL.equals(action)
                || WerewolfEngine.AUDIT_SEER.equals(action)
                || WerewolfEngine.AUDIT_WITCH_SAVE.equals(action)
                || WerewolfEngine.AUDIT_WITCH_POISON.equals(action)
                || WerewolfEngine.AUDIT_WITCH_SKIP.equals(action)
                || WerewolfEngine.AUDIT_DAWN.equals(action)
                || WerewolfEngine.AUDIT_VOTE.equals(action);
        if (!sensitive)
        {
            return;
        }
        boolean privileged = viewerSeat != null && Objects.equals(move.getSeatNo(), viewerSeat);
        if (!privileged)
        {
            move.setSeatNo(null);
            move.setUserId(null);
            move.setNickName(null);
            move.setAutoFlag(null);
            move.setDetailJson("{\"redacted\":true}");
        }
    }

    public GamePageResult<WerewolfRoomMessageVO> listRoomMessages(Long userId, Long roomId, long pageNum, long pageSize)
    {
        requireLogin(userId);
        GameWerewolfRoom room = requireRoom(roomId);
        GameWerewolfSeat mine = seatMapper.selectOne(seatMapper.seatQuery(roomId, userId));
        boolean ended = !GameWerewolfRoom.STATUS_PLAYING.equals(room.getStatus())
                && !GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus());
        if (mine == null && !ended)
        {
            throw new ServiceException("你不在该房间内");
        }
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<WerewolfRoomMessageVO> page = messageMapper.selectRoomPage(new Page<>(safePageNum, safePageSize), roomId);
        return new GamePageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 发送对局内消息 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfRoomMessageVO sendRoomMessage(Long userId, Long roomId, String content)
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
        GameWerewolfRoomMessage message = new GameWerewolfRoomMessage();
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

    /** 再来一局：全员确认后自动建新房（同规则/座次/房主/机器人）直接开局 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public WerewolfRematchVO rematch(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameWerewolfRoom room = roomMapper.lockForRematch(roomId);
            if (room == null || !GameWerewolfRoom.STATUS_SETTLED.equals(room.getStatus()))
            {
                throw new ServiceException("对局尚未结束");
            }
            GameWerewolfSeat mine = requireMySeat(roomId, userId);
            if (GameWerewolfSeat.FLAG_YES.equals(mine.getRematch()))
            {
                throw new ServiceException("你已确认再来一局");
            }
            mine.setRematch(GameWerewolfSeat.FLAG_YES);
            seatMapper.updateById(mine);
            List<GameWerewolfSeat> seats = listSeatEntities(roomId);
            WerewolfRematchVO vo = new WerewolfRematchVO();
            vo.setRoomId(roomId);
            vo.setRoomNo(room.getRoomNo());
            for (GameWerewolfSeat seat : seats)
            {
                boolean confirmed = GameWerewolfSeat.FLAG_YES.equals(seat.getIsBot())
                        || GameWerewolfSeat.FLAG_YES.equals(seat.getRematch());
                (confirmed ? vo.getConfirmedSeats() : vo.getPendingSeats()).add(seat.getSeatNo());
            }
            if (vo.getPendingSeats().isEmpty())
            {
                // 机器人座位自动确认；真人未点确认则不会进入此分支
                GameWerewolfRoom newRoom = new GameWerewolfRoom();
                newRoom.setRoomNo(generateRoomNo());
                newRoom.setGameType(TYPE_CODE);
                newRoom.setOwnerId(room.getOwnerId());
                newRoom.setAccessMode(room.getAccessMode());
                newRoom.setStatus(GameWerewolfRoom.STATUS_WAITING);
                newRoom.setRuleJson(room.getRuleJson());
                newRoom.setPlayerCount(room.getPlayerCount());
                newRoom.setDayNo(0);
                newRoom.setStateVersion(0);
                newRoom.setMoveCount(0);
                if (roomMapper.insert(newRoom) != 1)
                {
                    throw new ServiceException("创建新对局失败，请稍后重试");
                }
                for (GameWerewolfSeat seat : seats)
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

    public GameWerewolfRoom findRoom(Long roomId)
    {
        return roomId == null ? null : roomMapper.selectById(roomId);
    }

    public List<Long> listMemberUserIds(Long roomId)
    {
        return listSeatEntities(roomId).stream()
                .filter(seat -> seat.getIsBot() == null || seat.getIsBot() == 0)
                .map(GameWerewolfSeat::getUserId).toList();
    }

    public List<GameWerewolfRoom> findRunningRooms()
    {
        return roomMapper.selectRunningRooms();
    }

    /** 按当前快照构建推送结果（不改状态；启动恢复/再来一局跳转用） */
    public WerewolfOutcome findOutcomeForPush(Long roomId)
    {
        GameWerewolfRoom room = requireRoom(roomId);
        List<GameWerewolfSeat> seats = listSeatEntities(roomId);
        List<WerewolfSeatVO> seatBases = buildSeatBases(roomId, seats);
        WerewolfOutcome outcome = new WerewolfOutcome();
        outcome.roomId = roomId;
        outcome.roomNo = room.getRoomNo();
        if ((GameWerewolfRoom.STATUS_PLAYING.equals(room.getStatus())
                || GameWerewolfRoom.STATUS_SETTLED.equals(room.getStatus())) && room.getStateJson() != null)
        {
            WerewolfGameState state = cachedState(room);
            outcome.state = state;
            outcome.deadline = deadlineOf(state);
            for (GameWerewolfSeat seat : seats)
            {
                if (seat.getIsBot() != null && seat.getIsBot() == 1)
                {
                    continue;
                }
                outcome.states.put(seat.getUserId(), WerewolfViewBuilder.forState(roomId, room.getRoomNo(),
                        room.getStatus(), state, seatBases, seat.getSeatNo(), room.getOwnerId()));
                outcome.memberUserIds.add(seat.getUserId());
            }
        }
        else
        {
            for (GameWerewolfSeat seat : seats)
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
        GameWerewolfRoom room;

        WerewolfGameState state;

        int mySeat = -1;

        List<GameWerewolfSeat> seats;

        int baseMoveCount;
    }

    private TxContext beginTx(Long roomId, Long userId)
    {
        GameWerewolfRoom room = requireRoom(roomId);
        if (!GameWerewolfRoom.STATUS_PLAYING.equals(room.getStatus()) || room.getStateJson() == null)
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
            GameWerewolfSeat mine = tx.seats.stream()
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
    private WerewolfOutcome commitTx(TxContext tx, List<WerewolfAudit> audits, Long actorId,
            String eventAction, Long ownerId)
    {
        WerewolfGameState state = tx.state;
        boolean finished = state.isFinished();
        int newVersion = tx.room.getStateVersion() + 1;
        int totalMoves = tx.baseMoveCount + (audits == null ? 0 : audits.size());
        insertAudits(tx.room.getId(), toMoves(tx.room.getId(), tx.baseMoveCount, state, audits, tx.seats));
        if (finished)
        {
            String result = state.getSettlement() != null
                    && state.getSettlement().getWinnerCamp() != null
                    && "WOLF".equals(state.getSettlement().getWinnerCamp().name())
                    ? GameWerewolfRoom.RESULT_WOLF_WIN : GameWerewolfRoom.RESULT_GOOD_WIN;
            if (roomMapper.commitState(tx.room.getId(), GameWerewolfRoom.STATUS_PLAYING,
                    tx.room.getStateVersion(), GameWerewolfRoom.STATUS_SETTLED, state.getDayNo(), null,
                    null, null, writeValue(state), totalMoves, result,
                    LocalDateTime.now(), null) != 1)
            {
                throw new ServiceException("结算失败，房间状态已变化，请刷新");
            }
            if (roomMapper.settleRoom(tx.room.getId(), GameWerewolfRoom.STATUS_SETTLED, newVersion,
                    result, LocalDateTime.now()) != 1)
            {
                throw new ServiceException("结算固化失败，请刷新");
            }
            state.setVersion(newVersion);
            settleSeatsAndStats(tx.room, state, tx.seats);
            stateCache.remove(tx.room.getId());
        }
        else
        {
            if (roomMapper.commitState(tx.room.getId(), GameWerewolfRoom.STATUS_PLAYING,
                    tx.room.getStateVersion(), GameWerewolfRoom.STATUS_PLAYING, state.getDayNo(),
                    phaseName(state), currentSeatOf(state), deadlineOf(state), writeValue(state),
                    totalMoves, null, null, null) != 1)
            {
                throw new ServiceException("操作失败，请刷新后重试");
            }
            state.setVersion(newVersion);
            stateCache.put(tx.room.getId(), new CachedState(state, newVersion));
        }
        return buildOutcome(tx.room.getId(), eventAction, actorId, state, ownerId);
    }

    /** 房主 id（实时层推送用；房间不存在时返回 null） */
    private Long roomOwnerId(Long roomId)
    {
        GameWerewolfRoom room = roomMapper.selectById(roomId);
        return room == null ? null : room.getOwnerId();
    }

    private List<GameWerewolfMove> toMoves(Long roomId, int baseMoveCount, WerewolfGameState state,
            List<WerewolfAudit> audits, List<GameWerewolfSeat> seats)
    {
        List<GameWerewolfMove> moves = new ArrayList<>();
        if (audits == null)
        {
            return moves;
        }
        Map<Integer, Long> users = new HashMap<>();
        seats.forEach(seat -> users.put(seat.getSeatNo(), seat.getUserId()));
        int moveNo = baseMoveCount;
        for (WerewolfAudit item : audits)
        {
            GameWerewolfMove move = new GameWerewolfMove();
            move.setRoomId(roomId);
            move.setDayNo(Math.max(1, state.getDayNo()));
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

    private void insertAudits(Long roomId, List<GameWerewolfMove> moves)
    {
        for (GameWerewolfMove move : moves)
        {
            if (moveMapper.insert(move) != 1)
            {
                throw new ServiceException("审计日志写入失败");
            }
        }
    }

    private void settleSeatsAndStats(GameWerewolfRoom room, WerewolfGameState state, List<GameWerewolfSeat> seats)
    {
        List<GameUserStatService.SeatOutcome> outcomes = new ArrayList<>();
        for (GameWerewolfSeat seat : seats)
        {
            WerewolfPlayerState p = state.getPlayers().get(seat.getSeatNo());
            seat.setRole(p.getRole() == null ? null : p.getRole().name());
            seat.setDeathDay(p.getDeathDay());
            seat.setDeathCause(p.getDeathCause());
            seat.setIsWinner(p.getRole() != null && state.getSettlement() != null
                    && p.getRole().camp() == state.getSettlement().getWinnerCamp()
                    ? GameWerewolfSeat.FLAG_YES : GameWerewolfSeat.FLAG_NO);
            seatMapper.updateById(seat);
            if (seat.getIsBot() == null || seat.getIsBot() == 0)
            {
                outcomes.add(new GameUserStatService.SeatOutcome(seat.getUserId(),
                        GameWerewolfSeat.FLAG_YES.equals(seat.getIsWinner()), false, false));
            }
        }
        statService.recordOutcomes(TYPE_CODE, outcomes);
        // 终局铃铛（除机器人外全员）
        String reason = state.getSettlement() == null ? "" : state.getSettlement().getReason();
        for (GameWerewolfSeat seat : seats)
        {
            if (seat.getIsBot() != null && seat.getIsBot() == 1)
            {
                continue;
            }
            eventPublisher.publishEvent(UserModifiedEvent.of(room.getOwnerId(), seat.getUserId(),
                    UserModifiedEvent.DOMAIN_WEREWOLF, room.getId(),
                    "你们的一局狼人杀已结束（房间 " + room.getRoomNo() + "）：" + reason));
        }
    }

    // ==================== 快照构建 ====================

    /** 全员个人快照（动作结果推送） */
    private WerewolfOutcome buildOutcome(Long roomId, String eventAction, Long actorId,
            WerewolfGameState state, Long ownerId)
    {
        GameWerewolfRoom room = requireRoom(roomId);
        List<GameWerewolfSeat> seats = listSeatEntities(roomId);
        List<WerewolfSeatVO> seatBases = buildSeatBases(roomId, seats);
        WerewolfOutcome outcome = new WerewolfOutcome();
        outcome.roomId = roomId;
        outcome.roomNo = room.getRoomNo();
        outcome.eventAction = eventAction;
        outcome.actorUserId = actorId;
        outcome.state = state;
        outcome.deadline = deadlineOf(state);
        for (GameWerewolfSeat seat : seats)
        {
            if (seat.getIsBot() != null && seat.getIsBot() == 1)
            {
                continue;
            }
            outcome.states.put(seat.getUserId(), WerewolfViewBuilder.forState(roomId, room.getRoomNo(),
                    room.getStatus(), state, seatBases, seat.getSeatNo(), ownerId));
            outcome.memberUserIds.add(seat.getUserId());
        }
        if (state.isFinished())
        {
            outcome.over = WerewolfViewBuilder.overVo(roomId, room.getRoomNo(), state);
        }
        return outcome;
    }

    /** WAITING 房间简版快照（无引擎态） */
    private WerewolfOutcome buildWaitingOutcome(Long roomId, String eventAction, Long actorId)
    {
        GameWerewolfRoom room = requireRoom(roomId);
        List<WerewolfSeatVO> seatBases = buildSeatBases(roomId, listSeatEntities(roomId));
        WerewolfOutcome outcome = new WerewolfOutcome();
        outcome.roomId = roomId;
        outcome.roomNo = room.getRoomNo();
        outcome.eventAction = eventAction;
        outcome.actorUserId = actorId;
        for (WerewolfSeatVO base : seatBases)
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
    private WerewolfOutcome buildFinishedOutcome(Long roomId, String eventAction, Long actorId)
    {
        return buildWaitingOutcome(roomId, eventAction, actorId);
    }

    private WerewolfStateVO waitingOrFinishedState(GameWerewolfRoom room, List<WerewolfSeatVO> seatBases, int viewerSeat)
    {
        WerewolfRuleConfig rule = readRule(room.getRuleJson());
        WerewolfStateVO vo = new WerewolfStateVO();
        vo.setRoomId(room.getId());
        vo.setRoomNo(room.getRoomNo());
        vo.setGameType(TYPE_CODE);
        vo.setStatus(room.getStatus());
        vo.setRule(rule);
        vo.setRuleSummary(rule.summary());
        vo.setDayNo(room.getDayNo() == null ? 0 : room.getDayNo());
        vo.setServerTime(System.currentTimeMillis());
        vo.setVersion(room.getStateVersion());
        vo.setOwnerId(room.getOwnerId());
        vo.setMySeat(viewerSeat);
        vo.setAliveCount(seatBases.size());
        if (GameWerewolfRoom.STATUS_SETTLED.equals(room.getStatus()) && room.getStateJson() != null)
        {
            // 终局走引擎快照构建（ViewBuilder 终局自动全员亮牌并附结算明细）
            WerewolfGameState state = readState(room.getStateJson());
            state.setVersion(room.getStateVersion());
            return WerewolfViewBuilder.forState(room.getId(), room.getRoomNo(), room.getStatus(),
                    state, seatBases, viewerSeat, room.getOwnerId());
        }
        List<WerewolfSeatVO> seats = new ArrayList<>();
        for (WerewolfSeatVO base : seatBases)
        {
            base.setAlive(true);
            base.setRole(null);
            base.setRoleLabel(null);
            base.setDeathDay(0);
            seats.add(base);
        }
        vo.setSeats(seats);
        return vo;
    }

    private WerewolfGameState cachedState(GameWerewolfRoom room)
    {
        CachedState cached = stateCache.get(room.getId());
        if (cached != null && cached.version() == room.getStateVersion())
        {
            return cached.state();
        }
        WerewolfGameState state = readState(room.getStateJson());
        state.setVersion(room.getStateVersion());
        return state;
    }

    private List<WerewolfSeatVO> buildSeatBases(Long roomId, List<GameWerewolfSeat> seats)
    {
        List<WerewolfSeatVO> withUser = seatMapper.selectSeatsWithUser(roomId);
        Map<Integer, WerewolfSeatVO> byNo = new TreeMap<>();
        for (GameWerewolfSeat seat : seats)
        {
            WerewolfSeatVO base = withUser.stream()
                    .filter(item -> item.getSeatNo() != null && item.getSeatNo().equals(seat.getSeatNo()))
                    .findFirst()
                    .orElseGet(() -> {
                        WerewolfSeatVO vo = new WerewolfSeatVO();
                        vo.setSeatNo(seat.getSeatNo());
                        vo.setUserId(seat.getUserId());
                        vo.setReady(seat.getReady());
                        vo.setRematch(seat.getRematch());
                        return vo;
                    });
            if (seat.getIsBot() != null && seat.getIsBot() == 1)
            {
                base.setNickName(WerewolfViewBuilder.botName(seat.getSeatNo()));
                base.setAvatar(null);
                base.setIsBot(true);
            }
            byNo.put(seat.getSeatNo(), base);
        }
        return new ArrayList<>(byNo.values());
    }

    // ==================== 校验与辅助 ====================

    private void seatIn(Long userId, GameWerewolfRoom room)
    {
        if (!GameWerewolfRoom.STATUS_WAITING.equals(room.getStatus()))
        {
            throw new ServiceException("房间已开局或已结束，无法加入");
        }
        if (roomMapper.countActiveByUser(userId) >= MAX_ACTIVE_ROOMS
                && seatMapper.selectOne(seatMapper.seatQuery(room.getId(), userId)) == null)
        {
            throw new ServiceException("你参与的未结束狼人杀房间已达上限（" + MAX_ACTIVE_ROOMS + " 个）");
        }
        List<GameWerewolfSeat> seats = listSeatEntities(room.getId());
        if (seats.stream().anyMatch(seat -> Objects.equals(seat.getUserId(), userId)))
        {
            throw new ServiceException("你已在该房间内");
        }
        if (seats.size() >= room.getPlayerCount())
        {
            throw new ServiceException("房间已满员");
        }
        insertSeat(room.getId(), freeSeat(seats), userId, 0);
    }

    private static int freeSeat(List<GameWerewolfSeat> seats)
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
        GameWerewolfSeat seat = new GameWerewolfSeat();
        seat.setRoomId(roomId);
        seat.setSeatNo(seatNo);
        seat.setUserId(userId);
        seat.setIsBot(isBot);
        seat.setBotLevel(isBot == 1 ? "SIMPLE" : null);
        seat.setReady(isBot == 1 ? GameWerewolfSeat.FLAG_YES : GameWerewolfSeat.FLAG_NO);
        seat.setIsWinner(GameWerewolfSeat.FLAG_NO);
        seat.setRematch(GameWerewolfSeat.FLAG_NO);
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

    private void fillRooms(List<WerewolfRoomItemVO> rooms, Long userId)
    {
        if (rooms.isEmpty())
        {
            return;
        }
        List<WerewolfSeatVO> seats = seatMapper.selectSeatsWithUserBatch(
                rooms.stream().map(WerewolfRoomItemVO::getRoomId).toList());
        Map<Long, List<WerewolfSeatVO>> byRoom = new HashMap<>();
        for (WerewolfSeatVO seat : seats)
        {
            if (Boolean.TRUE.equals(seat.getIsBot()))
            {
                seat.setNickName(WerewolfViewBuilder.botName(seat.getSeatNo() == null ? 0 : seat.getSeatNo()));
                seat.setAvatar(null);
            }
            byRoom.computeIfAbsent(seat.getRoomId(), key -> new ArrayList<>()).add(seat);
        }
        for (WerewolfRoomItemVO room : rooms)
        {
            room.setGameType(TYPE_CODE);
            room.setSeats(byRoom.getOrDefault(room.getRoomId(), List.of()));
            WerewolfRuleConfig rule = readRule(room.getRuleJson());
            room.setRule(rule);
            room.setPlayerCount(rule.getPlayerCount());
            room.setRuleSummary(rule.summary());
            if (room.getResult() != null)
            {
                room.setResultLabel(GameWerewolfRoom.RESULT_WOLF_WIN.equals(room.getResult())
                        ? "狼人阵营获胜" : "好人阵营获胜");
            }
            WerewolfSeatVO mine = room.getSeats().stream()
                    .filter(seat -> userId.equals(seat.getUserId())).findFirst().orElse(null);
            room.setMySeat(mine == null ? -1 : mine.getSeatNo());
            room.setMyWinner(mine != null && mine.getIsWinner() != null && mine.getIsWinner() == 1);
        }
    }

    private GameWerewolfRoom requireRoom(Long roomId)
    {
        GameWerewolfRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            throw new ServiceException("房间不存在");
        }
        return room;
    }

    private GameWerewolfSeat requireMySeat(Long roomId, Long userId)
    {
        GameWerewolfSeat seat = seatMapper.selectOne(seatMapper.seatQuery(roomId, userId));
        if (seat == null)
        {
            throw new ServiceException("你不在该房间内");
        }
        return seat;
    }

    private List<GameWerewolfSeat> listSeatEntities(Long roomId)
    {
        return seatMapper.selectList(new LambdaQueryWrapper<GameWerewolfSeat>()
                .eq(GameWerewolfSeat::getRoomId, roomId).orderByAsc(GameWerewolfSeat::getSeatNo));
    }

    private void requireTypeEnabled()
    {
        GameType type = typeMapper.selectById(TYPE_CODE);
        if (type == null || type.getEnabled() == null || type.getEnabled() != 1)
        {
            throw new ServiceException("狼人杀暂未开放");
        }
    }

    private String typeName()
    {
        GameType type = typeMapper.selectById(TYPE_CODE);
        return type == null ? "狼人杀" : type.getName();
    }

    private void cancelPendingInvites(Long roomId)
    {
        List<Long> inviteeIds = werewolfInviteMapper.selectPendingInviteeIds(roomId);
        if (inviteeIds.isEmpty())
        {
            return;
        }
        werewolfInviteMapper.cancelPendingByRoom(roomId);
        GameWerewolfRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            return;
        }
        for (Long inviteeId : inviteeIds)
        {
            List<GameInvite> invites = werewolfInviteMapper.selectList(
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

    private void publishRoomEvents(GameWerewolfRoom room, Long actorId, String text)
    {
        for (GameWerewolfSeat seat : listSeatEntities(room.getId()))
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
        return "W" + stamp + String.format("%4s", random).replace(' ', '0').toUpperCase();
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

    private String writeValue(WerewolfGameState state)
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

    private WerewolfGameState readState(String json)
    {
        try
        {
            WerewolfGameState state = objectMapper.readValue(json, WerewolfGameState.class);
            state.getRule().normalize();
            return state;
        }
        catch (Exception exception)
        {
            log.error("狼人杀状态快照反序列化失败：{}", exception.getMessage());
            throw new ServiceException("对局状态恢复失败，请联系管理员");
        }
    }

    private String writeRule(WerewolfRuleConfig rule)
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

    private WerewolfRuleConfig readRule(String json)
    {
        if (json == null || json.isBlank())
        {
            return WerewolfRuleConfig.defaults();
        }
        try
        {
            return objectMapper.readValue(json, WerewolfRuleConfig.class).normalize();
        }
        catch (Exception exception)
        {
            log.warn("狼人杀规则反序列化失败，回落默认：{}", exception.getMessage());
            return WerewolfRuleConfig.defaults();
        }
    }

    private String phaseName(WerewolfGameState state)
    {
        return state.getPhase() == null || state.isFinished() ? null : state.getPhase().name();
    }

    private Integer currentSeatOf(WerewolfGameState state)
    {
        return WerewolfEngine.pendingSeat(state);
    }

    private LocalDateTime deadlineOf(WerewolfGameState state)
    {
        if (state == null || state.getDeadline() <= 0)
        {
            return null;
        }
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(state.getDeadline()), ZoneId.systemDefault());
    }
}
