package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.dto.NmsActionRequest;
import com.lxq.cloud.module.game.dto.NmsCreateRoomRequest;
import com.lxq.cloud.module.game.dto.NmsReplyRequest;
import com.lxq.cloud.module.game.entity.GameInvite;
import com.lxq.cloud.module.game.entity.GameNmsMove;
import com.lxq.cloud.module.game.entity.GameNmsRoom;
import com.lxq.cloud.module.game.entity.GameNmsRoomMessage;
import com.lxq.cloud.module.game.entity.GameNmsSeat;
import com.lxq.cloud.module.game.entity.GameType;
import com.lxq.cloud.module.game.enums.GameInviteStatus;
import com.lxq.cloud.module.game.mapper.GameInviteMapper;
import com.lxq.cloud.module.game.mapper.GameNmsMoveMapper;
import com.lxq.cloud.module.game.mapper.GameNmsRoomMapper;
import com.lxq.cloud.module.game.mapper.GameNmsRoomMessageMapper;
import com.lxq.cloud.module.game.mapper.GameNmsSeatMapper;
import com.lxq.cloud.module.game.mapper.GameTypeMapper;
import com.lxq.cloud.module.game.mapper.NmsInviteMapper;
import com.lxq.cloud.module.game.nms.engine.NmsEngine;
import com.lxq.cloud.module.game.nms.engine.NmsGameState;
import com.lxq.cloud.module.game.nms.engine.NmsPlayerState;
import com.lxq.cloud.module.game.nms.engine.NmsSkillRegistry;
import com.lxq.cloud.module.game.nms.engine.NmsViewBuilder;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.NmsInviteVO;
import com.lxq.cloud.module.game.vo.NmsMoveVO;
import com.lxq.cloud.module.game.vo.NmsOverVO;
import com.lxq.cloud.module.game.vo.NmsRematchVO;
import com.lxq.cloud.module.game.vo.NmsRoomItemVO;
import com.lxq.cloud.module.game.vo.NmsRoomMessageVO;
import com.lxq.cloud.module.game.vo.NmsSeatVO;
import com.lxq.cloud.module.game.vo.NmsStateVO;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

/**
 * 牛马杀房间服务（创建/入座/机器人/开局/动作/应答/超时/结算/再来一局/大厅/历史）。
 *
 * <p>状态管理：内存权威 NmsGameState（房间条带锁内变更）+ 全量快照 JSON 落库
 * （game_nms_room.state_json，条件 UPDATE 乐观锁）+ game_nms_move 审计日志。
 * 引擎输出按人脱敏快照（NmsViewBuilder）推送给全员，断线重连走 REST 详情同源。
 *
 * <p>结算固化：终局时座位冗余列（role/alive/hp/money/is_winner）+ game_user_stat 累计 +
 * 终局通知（DOMAIN_NMS 铃铛）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NmsRoomService
{
    public static final String TYPE_CODE = "nms";

    /** 单人同时参与的未结束牛马杀房间上限（防刷房） */
    private static final int MAX_ACTIVE_ROOMS = 3;

    /** 邀请有效期（分钟） */
    private static final int INVITE_TTL_MINUTES = 5;

    /** 未开局房间的惰性过期时长（小时） */
    private static final int STALE_ROOM_HOURS = 24;

    private static final int MAX_PAGE_SIZE = 50;

    private final GameNmsRoomMapper roomMapper;

    private final GameNmsSeatMapper seatMapper;

    private final GameNmsMoveMapper moveMapper;

    private final GameNmsRoomMessageMapper messageMapper;

    private final NmsInviteMapper nmsInviteMapper;

    private final GameInviteMapper inviteMapper;

    private final GameTypeMapper typeMapper;

    private final GameUserStatService statService;

    private final GameRoomAccessService accessService;

    private final ObjectMapper objectMapper;

    private final ApplicationEventPublisher eventPublisher;

    private final NmsViewBuilder viewBuilder;

    /** 单步应答限时（秒） */
    @Value("${game.nms.action-timeout-seconds:30}")
    private int actionTimeoutSeconds;

    /** 出牌阶段限时（秒；思考量大于单步应答） */
    @Value("${game.nms.play-timeout-seconds:60}")
    private int playTimeoutSeconds;

    /** 每整圈每名员工的生活成本（元） */
    @Value("${game.nms.life-cost:300}")
    private int lifeCost;

    /** 生活成本中转入公账的部分（元；其余视为消费离场，防公账单向通胀） */
    @Value("${game.nms.life-cost-to-company:100}")
    private int lifeCostToCompany;

    private NmsEngine engine;

    @PostConstruct
    public void init()
    {
        engine = new NmsEngine(new NmsEngine.NmsGameConfig(actionTimeoutSeconds, playTimeoutSeconds,
                lifeCost, lifeCostToCompany));
    }

    /** 房间条带锁（roomId 哈希取槽）：串行化同房间的入座/动作/超时/机器人 */
    private final Object[] roomLocks = createLocks();

    /** 内存态缓存（roomId → 引擎态；version 与 room.state_version 一致才可用） */
    private final Map<Long, CachedState> stateCache = new ConcurrentHashMap<>();

    private record CachedState(NmsGameState state, int version)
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
    public static class NmsOutcome
    {
        public Long roomId;

        public String roomNo;

        /** 接收者 userId → 个人脱敏快照 */
        public Map<Long, NmsStateVO> states = new LinkedHashMap<>();

        /** 人类成员 ID（推送目标） */
        public List<Long> memberUserIds = new ArrayList<>();

        public LocalDateTime deadline;

        public String eventAction;

        public Long actorUserId;

        /** 终局明细（结算推送用） */
        public NmsOverVO over;

        /** 引擎态（实时层判断是否调度机器人） */
        public NmsGameState state;
    }

    // ==================== 房间生命周期 ====================

    /** 创建房间（WAITING；创建者即 0 号座位；withBots=true 机器人补满并直接开局） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome createRoom(Long userId, NmsCreateRoomRequest request)
    {
        requireLogin(userId);
        int mode = request == null || request.getPlayerMode() == null ? 0 : request.getPlayerMode();
        if (mode < 4 || mode > 8)
        {
            throw new ServiceException("牛马杀支持 4~8 人");
        }
        String botLevel = normalizeBotLevel(request == null ? null : request.getBotLevel());
        requireTypeEnabled();
        if (roomMapper.countActiveByUser(userId) >= MAX_ACTIVE_ROOMS)
        {
            throw new ServiceException("你参与的未结束牛马杀房间已达上限（" + MAX_ACTIVE_ROOMS + " 个）");
        }
        GameNmsRoom room = new GameNmsRoom();
        room.setRoomNo(generateRoomNo());
        room.setGameType(TYPE_CODE);
        room.setPlayerMode(mode);
        room.setBotLevel(botLevel);
        room.setOwnerId(userId);
        room.setAccessMode(GameRoomAccessService.normalize(request == null ? null : request.getAccessMode()));
        room.setStatus(GameNmsRoom.STATUS_WAITING);
        room.setRoundNo(0);
        room.setStateVersion(0);
        room.setMoveCount(0);
        if (roomMapper.insert(room) != 1)
        {
            throw new ServiceException("创建房间失败，请稍后重试");
        }
        insertSeat(room.getId(), 0, userId, 0, null);
        boolean withBots = request != null && Boolean.TRUE.equals(request.getWithBots());
        if (withBots)
        {
            List<GameNmsSeat> seats = listSeatEntities(room.getId());
            for (int seatNo = seats.size(); seatNo < mode; seatNo++)
            {
                insertSeat(room.getId(), seatNo, botVirtualId(seatNo), 1, botLevel);
            }
        }
        NmsOutcome outcome = buildWaitingOutcome(room.getId(), "created", userId);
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
        GameNmsRoom room = requireRoom(roomId);
        if (!GameNmsRoom.STATUS_WAITING.equals(room.getStatus())) throw new ServiceException("房间当前不可转换");
        seatMapper.delete(new LambdaQueryWrapper<GameNmsSeat>().eq(GameNmsSeat::getRoomId, roomId));
        room.setOwnerId(-2L);
        roomMapper.updateById(room);
    }

    public void expireBotOpenRooms(LocalDateTime cutoff)
    {
        roomMapper.selectList(new LambdaQueryWrapper<GameNmsRoom>().eq(GameNmsRoom::getOwnerId, -2L)
                .eq(GameNmsRoom::getStatus, GameNmsRoom.STATUS_WAITING).lt(GameNmsRoom::getCreateTime, cutoff))
                .forEach(room -> { room.setStatus(GameNmsRoom.STATUS_EXPIRED); roomMapper.updateById(room); });
    }

    /** 房主加机器人（WAITING 期；补到人数上限为止） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome addBot(Long userId, Long roomId, String botLevel)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameNmsRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以添加机器人");
            }
            if (!GameNmsRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始，无法添加机器人");
            }
            List<GameNmsSeat> seats = listSeatEntities(roomId);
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
            insertSeat(roomId, freeSeat, botVirtualId(freeSeat), 1,
                    botLevel == null ? room.getBotLevel() : normalizeBotLevel(botLevel));
            return buildWaitingOutcome(roomId, "bot_added", userId);
        }
    }

    /** 房主移除机器人（WAITING 期） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome removeBot(Long userId, Long roomId, Integer seatNo)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameNmsRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以移除机器人");
            }
            if (!GameNmsRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始，无法移除机器人");
            }
            GameNmsSeat seat = seatMapper.selectOne(seatMapper.seatQuery(roomId, null)
                    .eq(GameNmsSeat::getSeatNo, seatNo));
            if (seat == null || seat.getIsBot() == null || seat.getIsBot() != 1)
            {
                throw new ServiceException("该座位不是机器人");
            }
            seatMapper.deleteById(seat.getId());
            return buildWaitingOutcome(roomId, "bot_removed", userId);
        }
    }

    /** 房主开始游戏（WAITING；已入座 4~8 人即可开局，不足部分不再等） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome startGame(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameNmsRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以开始游戏");
            }
            if (!GameNmsRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始或已结束");
            }
            return startInternal(userId, roomId);
        }
    }

    /** 开局内部实现（锁内调用）：发身份/发牌/常驻卡收集，状态 PLAYING + 首份快照 */
    private NmsOutcome startInternal(Long userId, Long roomId)
    {
        GameNmsRoom room = requireRoom(roomId);
        List<GameNmsSeat> seats = listSeatEntities(roomId);
        if (seats.size() < 4 || seats.size() > 8)
        {
            throw new ServiceException("牛马杀需要 4~8 名玩家（当前 " + seats.size() + " 人）");
        }
        // 昵称随开局写入引擎态：日志/提示一律显示昵称（真人昵称、机器人 AI·xx），禁止 P 编号
        Map<Integer, String> names = new HashMap<>();
        for (NmsSeatVO base : buildSeatBases(roomId, seats))
        {
            names.put(base.getSeatNo(), base.getNickName());
        }
        List<NmsEngine.NmsSeatInit> inits = seats.stream()
                .map(seat -> new NmsEngine.NmsSeatInit(seat.getUserId(),
                        seat.getIsBot() != null && seat.getIsBot() == 1,
                        seat.getBotLevel(),
                        names.get(seat.getSeatNo()) != null ? names.get(seat.getSeatNo())
                                : NmsViewBuilder.botName(seat.getSeatNo())))
                .toList();
        NmsGameState state = engine.newGame(roomId, inits, room.getBotLevel());
        engine.drain(state);
        if (roomMapper.commitState(room.getId(), GameNmsRoom.STATUS_WAITING, 0,
                GameNmsRoom.STATUS_PLAYING, state.getRound(), phaseName(state),
                currentSeatOf(state), deadlineOf(state), writeValue(state), state.getMoveCount() + 1,
                null, null, null, LocalDateTime.now()) != 1)
        {
            throw new ServiceException("开局失败，房间状态已变化，请刷新");
        }
        state.setMoveCount(state.getMoveCount() + 1);
        state.setVersion(1);
        stateCache.put(roomId, new CachedState(state, 1));
        // 开局审计行（START；使 move 表行数与 room.move_count 一致）
        GameNmsMove startMove = new GameNmsMove();
        startMove.setRoomId(roomId);
        startMove.setRoundNo(state.getRound());
        startMove.setMoveNo(1);
        startMove.setAction("START");
        startMove.setDetailJson("{\"mode\":" + room.getPlayerMode() + ",\"bossSeat\":" + state.getBossSeat() + "}");
        startMove.setAutoFlag(0);
        moveMapper.insert(startMove);
        // 开局身份落座位表（历史/后台可见）
        for (int i = 0; i < seats.size(); i++)
        {
            GameNmsSeat seat = seats.get(i);
            seat.setRole(state.getPlayers().get(i).getRole().name());
            seat.setAlive(1);
            seat.setHp(state.getPlayers().get(i).getHp());
            seatMapper.updateById(seat);
        }
        nmsInviteMapper.cancelPendingByRoom(roomId);
        return buildOutcome(room.getId(), "started", userId, state);
    }

    /** 按房间号加入（WAITING 且未满员） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome joinByNo(Long userId, String roomNo)
    {
        requireLogin(userId);
        if (roomNo == null || roomNo.isBlank())
        {
            throw new ServiceException("请输入房间号");
        }
        GameNmsRoom room = roomMapper.selectOne(new LambdaQueryWrapper<GameNmsRoom>()
                .eq(GameNmsRoom::getRoomNo, roomNo.strip().toUpperCase()));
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
    public NmsOutcome joinRoom(Long userId, Long roomId)
    {
        return joinRoom(userId, roomId, false);
    }

    /** 通过群聊游戏卡片加入时视为持有房间链接，跳过好友/房号模式限制。 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome joinRoom(Long userId, Long roomId, boolean viaLink)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameNmsRoom room = requireRoom(roomId);
            if (Objects.equals(room.getOwnerId(), -2L)) { room.setOwnerId(userId); roomMapper.updateById(room); }
            if (!viaLink) accessService.requireAllowed(room.getAccessMode(), room.getOwnerId(), userId, false);
            seatIn(userId, room);
            return buildWaitingOutcome(roomId, "joined", userId);
        }
    }

    /**
     * 退出房间：WAITING 成员退出=释放座位（房主退出=解散房间）；
     * PLAYING 成员退出=整房流局（ABORTED 不计战绩，防中途逃跑破坏身份局）。
     */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome leaveRoom(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameNmsRoom room = requireRoom(roomId);
            GameNmsSeat seat = requireMySeat(roomId, userId);
            if (GameNmsRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                if (Objects.equals(room.getOwnerId(), userId))
                {
                    return cancelInternal(room, userId);
                }
                seatMapper.deleteById(seat.getId());
                return buildWaitingOutcome(roomId, "left", userId);
            }
            if (GameNmsRoom.STATUS_PLAYING.equals(room.getStatus()))
            {
                cancelPendingInvites(roomId);
                // 流局：整房 ABORTED 不计战绩（防中途逃跑破坏身份局）
                room.setStatus(GameNmsRoom.STATUS_ABORTED);
                room.setDeadline(null);
                room.setCurrentSeat(null);
                roomMapper.updateById(room);
                stateCache.remove(roomId);
                publishRoomEvents(room, userId, "牛马杀房间 " + room.getRoomNo() + " 因成员退出已流局");
                return buildFinishedOutcome(roomId, "aborted", userId, null);
            }
            throw new ServiceException("对局已结束，无需退出");
        }
    }

    /** 房主取消未开局房间（关联待响应邀请一并取消） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome cancelRoom(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameNmsRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以取消房间");
            }
            if (!GameNmsRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("对局已开始或已结束，无法取消");
            }
            return cancelInternal(room, userId);
        }
    }

    private NmsOutcome cancelInternal(GameNmsRoom room, Long actorId)
    {
        cancelPendingInvites(room.getId());
        room.setStatus(GameNmsRoom.STATUS_CANCELED);
        roomMapper.updateById(room);
        publishRoomEvents(room, actorId, "房主解散了牛马杀房间 " + room.getRoomNo());
        return buildFinishedOutcome(room.getId(), "canceled", actorId, null);
    }

    // ==================== 邀请（复用 game_invite） ====================

    /** 邀请好友入座 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsInviteVO invite(Long userId, Long roomId, Long inviteeId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireValidId(inviteeId, "受邀用户ID不合法");
        synchronized (lockFor(roomId))
        {
            GameNmsRoom room = requireRoom(roomId);
            if (!Objects.equals(room.getOwnerId(), userId))
            {
                throw new ServiceException("只有房主可以发送邀请");
            }
            if (!GameNmsRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                throw new ServiceException("房间已开局或已结束，无法邀请");
            }
            if (Objects.equals(inviteeId, userId))
            {
                throw new ServiceException("不能邀请自己");
            }
            if (nmsInviteMapper.selectAvailableUserId(inviteeId) == null)
            {
                throw new ServiceException("受邀用户不存在或不可用");
            }
            if (seatMapper.selectOne(seatMapper.seatQuery(roomId, inviteeId)) != null)
            {
                throw new ServiceException("对方已在房间内");
            }
            inviteMapper.expireStaleInvites();
            if (nmsInviteMapper.selectPendingId(roomId, inviteeId) != null)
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
            if (nmsInviteMapper.insert(invite) != 1)
            {
                throw new ServiceException("发送邀请失败，请稍后重试");
            }
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, inviteeId,
                    UserModifiedEvent.DOMAIN_NMS_INVITE, invite.getId(),
                    "邀请你加入牛马杀房间 " + room.getRoomNo() + "（" + room.getPlayerMode() + " 人局）"));
            eventPublisher.publishEvent(new GameInviteEvent(invite.getId(), roomId, room.getRoomNo(),
                    TYPE_CODE, typeName(), userId, inviteeId, GameInviteEvent.STATUS_PENDING));
            NmsInviteVO fresh = nmsInviteMapper.selectNmsPendingByInvitee(inviteeId).stream()
                    .filter(item -> Objects.equals(item.getId(), invite.getId()))
                    .findFirst().orElse(null);
            if (fresh != null)
            {
                fresh.setGameName(typeName());
            }
            return fresh;
        }
    }

    /** 我的待响应牛马杀邀请 */
    public List<NmsInviteVO> pendingInvites(Long userId)
    {
        requireLogin(userId);
        inviteMapper.expireStaleInvites();
        expireStale();
        return nmsInviteMapper.selectNmsPendingByInvitee(userId).stream()
                .peek(invite -> invite.setGameName(typeName())).toList();
    }

    /** 接受邀请=入座 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome acceptInvite(Long userId, Long inviteId)
    {
        requireLogin(userId);
        requireValidId(inviteId, "邀请ID不合法");
        inviteMapper.expireStaleInvites();
        GameInvite invite = nmsInviteMapper.selectById(inviteId);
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
            GameNmsRoom room = requireRoom(roomId);
            if (!GameNmsRoom.STATUS_WAITING.equals(room.getStatus()))
            {
                invite.setStatus(GameInviteStatus.EXPIRED.name());
                nmsInviteMapper.updateById(invite);
                throw new ServiceException("房间已开局，邀请失效");
            }
            try
            {
                seatIn(userId, room);
            }
            catch (ServiceException exception)
            {
                invite.setStatus(GameInviteStatus.EXPIRED.name());
                nmsInviteMapper.updateById(invite);
                throw exception;
            }
            invite.setStatus(GameInviteStatus.ACCEPTED.name());
            nmsInviteMapper.updateById(invite);
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, invite.getInviterId(),
                    UserModifiedEvent.DOMAIN_NMS, roomId,
                    "接受了你的牛马杀邀请（房间 " + room.getRoomNo() + "）"));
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
        GameInvite invite = nmsInviteMapper.selectById(inviteId);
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
        nmsInviteMapper.updateById(invite);
        GameNmsRoom room = roomMapper.selectById(invite.getRoomId());
        if (room != null)
        {
            eventPublisher.publishEvent(UserModifiedEvent.of(userId, invite.getInviterId(),
                    UserModifiedEvent.DOMAIN_NMS, room.getId(), "拒绝了你的牛马杀邀请"));
            eventPublisher.publishEvent(new GameInviteEvent(inviteId, room.getId(), room.getRoomNo(),
                    TYPE_CODE, typeName(), invite.getInviterId(), userId, GameInviteEvent.STATUS_REJECTED));
        }
    }

    // ==================== 对局动作 ====================

    /** 出牌动作（REST 备用通道；主通道为 WS nms_action 帧） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome act(Long userId, Long roomId, NmsActionRequest request)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        if (request == null || request.getAction() == null || request.getAction().isBlank())
        {
            throw new ServiceException("缺少动作类型");
        }
        synchronized (lockFor(roomId))
        {
            try
            {
                TxContext tx = beginTx(roomId, userId);
                int seat = tx.mySeat;
                List<NmsEngine.NmsAudit> audits = engine.act(tx.state, seat,
                        new NmsEngine.NmsActionReq(request.getAction(), request.getCardUids(),
                                request.getTargetSeat(), request.getTargetSeatB(), request.getSkillCode(),
                                request.getSlot(), request.getMoney()));
                return commitTx(tx, audits, userId, null);
            }
            catch (RuntimeException exception)
            {
                // 引擎在缓存态上就地修改：任何异常（含合法校验拒绝）都必须丢弃缓存，
                // 否则内存态与已回滚的 DB 快照分叉，后续动作/定时器持续异常（2026-09-17 房 10/12 事故）
                stateCache.remove(roomId);
                throw exception;
            }
        }
    }

    /** 询问应答/收集提交 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome reply(Long userId, Long roomId, NmsReplyRequest request)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        if (request == null || request.getChoice() == null)
        {
            throw new ServiceException("缺少应答选择");
        }
        synchronized (lockFor(roomId))
        {
            try
            {
                TxContext tx = beginTx(roomId, userId);
                List<NmsEngine.NmsAudit> audits = engine.reply(tx.state, tx.mySeat,
                        new NmsEngine.NmsReplyReq(request.getChoice(), request.getCardUids(),
                                request.getPayloadSeat(), request.getSkillCode(), request.getSlot()));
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
     * 优先级：当前待动作者为机器人 → 机器人决策；否则超时默认处理。
     */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome autoAct(Long roomId)
    {
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            try
            {
                GameNmsRoom room = roomMapper.selectById(roomId);
                if (room == null || !GameNmsRoom.STATUS_PLAYING.equals(room.getStatus())
                        || room.getDeadline() == null)
                {
                    return null;
                }
                TxContext tx = beginTx(roomId, null);
                Integer pending = pendingSeatOf(tx.state);
                if (pending == null)
                {
                    // 无待动作现场（历史失败动作污染的缓存/异常快照）：丢弃缓存 → 从 DB 快照重建
                    // → 按停滞规则自愈一次；仍无待动作才抛错走断路器（勿静默 null：会 500ms 无限轮询）
                    stateCache.remove(roomId);
                    tx = beginTx(roomId, null);
                    List<NmsEngine.NmsAudit> audits = engine.repair(tx.state);
                    if (pendingSeatOf(tx.state) == null)
                    {
                        throw new ServiceException("牛马杀房间无待动作现场（阶段 " + tx.state.getPhase()
                                + "），请重新开局");
                    }
                    log.warn("牛马杀无待动作现场已自愈：roomId={}，审计 {} 行", roomId, audits.size());
                    return commitTx(tx, audits, null, null);
                }
                // 机器人待动作随时可代跑（提前于 deadline 的拟人延迟）；人类仅在超时后按默认处理
                boolean botTurn = tx.state.getPlayers().get(pending).isBot();
                if (!botTurn && room.getDeadline().isAfter(LocalDateTime.now()))
                {
                    return null;
                }
                NmsOutcome outcome;
                if (botTurn)
                {
                    if (tx.state.getAsk() == null)
                    {
                        // 多人收集期待机器人提交：正常创建时已预填（bot 不可中途入局/死亡），
                        // 走到此分支属于异常现场——抛错走定时器失败断路器（连续 8 次流局）
                        throw new ServiceException("牛马杀收集期出现未预填的机器人，房间状态异常");
                    }
                    NmsBotDecision decision = NmsBotServiceHolder.decide(engine, tx.state, pending);
                    List<NmsEngine.NmsAudit> audits;
                    if (decision.reply())
                    {
                        audits = engine.reply(tx.state, pending, decision.replyReq());
                    }
                    else
                    {
                        audits = engine.act(tx.state, pending, decision.actionReq());
                    }
                    outcome = commitTx(tx, audits, actorUserId(tx, pending), null);
                }
                else
                {
                    List<NmsEngine.NmsAudit> audits = engine.onTimeout(tx.state);
                    outcome = commitTx(tx, audits, null, null);
                }
                return outcome;
            }
            catch (RuntimeException exception)
            {
                stateCache.remove(roomId);
                throw exception;
            }
        }
    }

    /** 当前待动作座位（询问者优先；收集中取首个未提交者；无=null）。
     *  独立 if 赋值——int/Integer 混合三元会被整体提升为 int，null 分支拆箱 NPE（2026-09-17 事故） */
    static Integer pendingSeatOf(NmsGameState state)
    {
        if (state.getAsk() != null)
        {
            return state.getAsk().getSeat();
        }
        if (state.getCollect() != null && state.getCollect().getPending() != null
                && !state.getCollect().getPending().isEmpty())
        {
            return state.getCollect().getPending().get(0);
        }
        return null;
    }

    /**
     * 停滞修复（启动扫描/运维兜底）：队列空转的冻结现场由引擎自愈续跑后固化。
     * 无停滞时仅重写快照（版本 +1）并返回最新态——调用方据此重挂定时器/推送。
     */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome repairStalled(Long roomId)
    {
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            try
            {
                GameNmsRoom room = roomMapper.selectById(roomId);
                if (room == null || !GameNmsRoom.STATUS_PLAYING.equals(room.getStatus())
                        || room.getStateJson() == null)
                {
                    return null;
                }
                TxContext tx = beginTx(roomId, null);
                List<NmsEngine.NmsAudit> audits = engine.repair(tx.state);
                if (!audits.isEmpty())
                {
                    log.warn("牛马杀停滞房间已恢复推进：roomId={}，审计 {} 行", roomId, audits.size());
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

    /**
     * 定时器连续失败兜底：异常房间流局（ABORTED 不计战绩）。
     * 引擎异常会导致同一条动作路径反复回滚重试（1 秒一次无限刷日志），此处主动止血。
     */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsOutcome abortStuck(Long roomId)
    {
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameNmsRoom room = roomMapper.selectById(roomId);
            if (room == null || !GameNmsRoom.STATUS_PLAYING.equals(room.getStatus()))
            {
                return null;
            }
            cancelPendingInvites(roomId);
            room.setStatus(GameNmsRoom.STATUS_ABORTED);
            room.setDeadline(null);
            room.setCurrentSeat(null);
            roomMapper.updateById(room);
            stateCache.remove(roomId);
            publishRoomEvents(room, null, "牛马杀房间 " + room.getRoomNo() + " 因服务异常已流局");
            return buildFinishedOutcome(roomId, "aborted", null, null);
        }
    }

    /** 机器人决策的传递载体（避免服务层直接依赖 bot 包内部类型） */
    public record NmsBotDecision(boolean reply, NmsEngine.NmsReplyReq replyReq, NmsEngine.NmsActionReq actionReq)
    {
    }

    /** 机器人决策持有器（延迟注入打破循环依赖；由 NmsBotService 注册实现） */
    public static class NmsBotServiceHolder
    {
        private static TriFunction<NmsEngine, NmsGameState, Integer, NmsBotDecision> decider;

        public interface TriFunction<A, B, C, R>
        {
            R apply(A a, B b, C c);
        }

        public static void register(TriFunction<NmsEngine, NmsGameState, Integer, NmsBotDecision> impl)
        {
            decider = impl;
        }

        public static NmsBotDecision decide(NmsEngine engine, NmsGameState state, int seat)
        {
            if (decider == null)
            {
                throw new ServiceException("机器人决策器未就绪");
            }
            return decider.apply(engine, state, seat);
        }
    }

    /** 旧快照（2026-09-17 前落库）补昵称：内存里补上并随本次动作路径一并固化 */
    private void ensureNickNames(NmsGameState state, List<NmsSeatVO> seatBases)
    {
        for (NmsPlayerState p : state.getPlayers())
        {
            if (p.getNickName() != null && !p.getNickName().isBlank())
            {
                continue;
            }
            NmsSeatVO base = seatBases.stream()
                    .filter(item -> item.getSeatNo() != null && item.getSeatNo() == p.getSeat())
                    .findFirst().orElse(null);
            p.setNickName(base != null && base.getNickName() != null && !base.getNickName().isBlank()
                    ? base.getNickName()
                    : (p.isBot() ? NmsViewBuilder.botName(p.getSeat()) : "玩家" + p.getSeat()));
        }
    }

    private Long actorUserId(TxContext tx, int seat)
    {
        return tx.seats.stream().filter(item -> item.getSeatNo() == seat)
                .map(GameNmsSeat::getUserId).findFirst().orElse(null);
    }

    // ==================== 实时层辅助（NmsRealtimeService 使用） ====================

    /** 房间查询（null 安全） */
    public GameNmsRoom findRoom(Long roomId)
    {
        if (roomId == null || roomId <= 0)
        {
            return null;
        }
        return roomMapper.selectById(roomId);
    }

    /** 房间人类成员 ID（推送目标） */
    public List<Long> listMemberUserIds(Long roomId)
    {
        return listSeatEntities(roomId).stream()
                .filter(seat -> seat.getIsBot() == null || seat.getIsBot() != 1)
                .map(GameNmsSeat::getUserId)
                .filter(Objects::nonNull)
                .toList();
    }

    /** 服务器重启恢复：进行中房间清单（实时层重挂超时定时器） */
    public List<GameNmsRoom> findRunningRooms()
    {
        return roomMapper.selectRunningRooms();
    }

    /** 现状快照构建（再来一局建新房等场景的独立推送入口） */
    public NmsOutcome findOutcomeForPush(Long roomId)
    {
        GameNmsRoom room = findRoom(roomId);
        if (room == null)
        {
            return null;
        }
        if (GameNmsRoom.STATUS_PLAYING.equals(room.getStatus()))
        {
            CachedState cached = stateCache.get(roomId);
            NmsGameState state = cached != null && cached.version() == room.getStateVersion()
                    ? cached.state() : readState(room.getStateJson());
            state.setRandom(new java.security.SecureRandom());
            return buildOutcome(roomId, null, null, state);
        }
        return buildWaitingOutcome(roomId, null, null);
    }

    // ==================== 事务上下文 ====================

    private final class TxContext
    {
        GameNmsRoom room;

        NmsGameState state;

        int mySeat = -1;

        GameNmsSeat mySeatEntity;

        List<GameNmsSeat> seats;

        List<NmsSeatVO> seatBases;

        List<GameNmsMove> moves = new ArrayList<>();

        int baseMoveCount;

        Long seatUserOf(int seat)
        {
            return seats.stream().filter(item -> item.getSeatNo() == seat)
                    .map(GameNmsSeat::getUserId).findFirst().orElse(null);
        }
    }

    /**
     * 事务上下文装配：加载房间 + 引擎态（缓存或反序列化）+ 成员表。
     *
     * @param userId 动作者（null=系统超时/机器人触发）
     */
    private TxContext beginTx(Long roomId, Long userId)
    {
        GameNmsRoom room = requireRoom(roomId);
        if (!GameNmsRoom.STATUS_PLAYING.equals(room.getStatus()) || room.getStateJson() == null)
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
        tx.state.setRandom(new java.security.SecureRandom());
        tx.seatBases = buildSeatBases(roomId, tx.seats);
        ensureNickNames(tx.state, tx.seatBases);
        if (userId != null)
        {
            GameNmsSeat mine = tx.seats.stream()
                    .filter(seat -> Objects.equals(seat.getUserId(), userId)).findFirst().orElse(null);
            if (mine == null)
            {
                throw new ServiceException("你不在该房间内");
            }
            tx.mySeat = mine.getSeatNo();
            tx.mySeatEntity = mine;
        }
        return tx;
    }

    /** 事务提交：引擎审计落库 + 快照固化 + 终局结算 + 全员个人快照 */
    private NmsOutcome commitTx(TxContext tx, List<NmsEngine.NmsAudit> audits, Long actorId, String eventAction)
    {
        NmsGameState state = tx.state;
        boolean finished = state.isFinished();
        int newVersion = tx.room.getStateVersion() + 1;
        // 审计行
        int moveNo = tx.baseMoveCount;
        for (NmsEngine.NmsAudit item : audits == null ? List.<NmsEngine.NmsAudit>of() : audits)
        {
            GameNmsMove move = new GameNmsMove();
            move.setRoomId(tx.room.getId());
            move.setRoundNo(state.getRound() == 0 ? 1 : state.getRound());
            move.setMoveNo(++moveNo);
            move.setSeatNo(item.seat() >= 0 ? item.seat() : null);
            move.setUserId(resolveAuditUser(tx, item.seat()));
            move.setAction(item.action());
            move.setDetailJson(item.detailJson());
            move.setAutoFlag(item.auto() ? 1 : 0);
            tx.moves.add(move);
        }
        for (GameNmsMove move : tx.moves)
        {
            if (moveMapper.insert(move) != 1)
            {
                throw new ServiceException("审计日志写入失败");
            }
        }
        int totalMoves = tx.baseMoveCount + (audits == null ? 0 : audits.size());
        if (finished)
        {
            // 终局：先固化终局快照（SETTLED 行），再落座位冗余与战绩
            if (roomMapper.commitState(tx.room.getId(), GameNmsRoom.STATUS_PLAYING,
                    tx.room.getStateVersion(), GameNmsRoom.STATUS_SETTLED, state.getRound(), null,
                    null, null, writeValue(state), totalMoves, state.getResult(), state.getWinnerCamp(),
                    LocalDateTime.now(), null) != 1)
            {
                throw new ServiceException("结算失败，房间状态已变化，请刷新");
            }
            if (roomMapper.settleRoom(tx.room.getId(), GameNmsRoom.STATUS_SETTLED, newVersion,
                    state.getResult(), state.getWinnerCamp(), LocalDateTime.now()) != 1)
            {
                throw new ServiceException("结算固化失败，请刷新");
            }
            state.setVersion(newVersion);
            settleSeatsAndStats(tx.room, state, tx.seats);
            stateCache.remove(tx.room.getId());
        }
        else
        {
            if (roomMapper.commitState(tx.room.getId(), GameNmsRoom.STATUS_PLAYING,
                    tx.room.getStateVersion(), GameNmsRoom.STATUS_PLAYING, state.getRound(),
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

    private Long resolveAuditUser(TxContext tx, int seat)
    {
        if (seat < 0)
        {
            return null;
        }
        return tx.seats.stream().filter(item -> item.getSeatNo() == seat)
                .map(GameNmsSeat::getUserId).findFirst().orElse(null);
    }

    /** 终局：座位冗余列 + 战绩累计 + 通知事件 */
    private void settleSeatsAndStats(GameNmsRoom room, NmsGameState state, List<GameNmsSeat> seats)
    {
        List<GameUserStatService.SeatOutcome> outcomes = new ArrayList<>();
        for (GameNmsSeat seat : seats)
        {
            var p = state.getPlayers().get(seat.getSeatNo());
            seat.setRole(p.getRole().name());
            seat.setAlive(p.isAlive() ? 1 : 0);
            seat.setHp(p.getHp());
            seat.setMoney(p.isBoss() ? state.getCompanyMoney() : p.getMoney());
            seat.setIsWinner(state.getWinnerSeats().contains(seat.getSeatNo())
                    ? GameNmsSeat.WINNER_YES : GameNmsSeat.WINNER_NO);
            seatMapper.updateById(seat);
            outcomes.add(new GameUserStatService.SeatOutcome(seat.getUserId(),
                    state.getWinnerSeats().contains(seat.getSeatNo()), false, false));
        }
        statService.recordOutcomes(TYPE_CODE, outcomes);
        // 终局铃铛（除机器人外全员）
        for (GameNmsSeat seat : seats)
        {
            if (seat.getIsBot() != null && seat.getIsBot() == 1)
            {
                continue;
            }
            eventPublisher.publishEvent(UserModifiedEvent.of(room.getOwnerId(), seat.getUserId(),
                    UserModifiedEvent.DOMAIN_NMS, room.getId(),
                    "你们的一局牛马杀已结束（房间 " + room.getRoomNo() + "）："
                            + state.getEndReason()));
        }
    }

    // ==================== 查询 ====================

    /** 房间详情=我的视角全量快照（断线重连恢复入口；成员可见，终局后全员可见） */
    public NmsStateVO detail(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        GameNmsRoom room = requireRoom(roomId);
        GameNmsSeat mine = seatMapper.selectOne(seatMapper.seatQuery(roomId, userId));
        if (mine == null && !GameNmsRoom.STATUS_SETTLED.equals(room.getStatus())
                && !GameNmsRoom.STATUS_ABORTED.equals(room.getStatus())
                && !GameNmsRoom.STATUS_CANCELED.equals(room.getStatus())
                && !GameNmsRoom.STATUS_EXPIRED.equals(room.getStatus()))
        {
            throw new ServiceException("你不在该房间内");
        }
        List<GameNmsSeat> seats = listSeatEntities(roomId);
        List<NmsSeatVO> seatBases = buildSeatBases(roomId, seats);
        int mySeatNo = mine == null ? -1 : mine.getSeatNo();
        // PLAYING/SETTLED 均从快照构建完整视图（SETTLED 含全员亮身份与终局明细）
        if ((GameNmsRoom.STATUS_PLAYING.equals(room.getStatus())
                || GameNmsRoom.STATUS_SETTLED.equals(room.getStatus()))
                && room.getStateJson() != null)
        {
            CachedState cached = stateCache.get(roomId);
            NmsGameState state = cached != null && cached.version() == room.getStateVersion()
                    ? cached.state() : readState(room.getStateJson());
            if (cached == null || cached.version() != room.getStateVersion())
            {
                state.setVersion(room.getStateVersion());
            }
            return viewBuilder.forState(roomId, room.getRoomNo(), state, seatBases, mySeatNo);
        }
        return waitingOrFinishedState(room, seatBases, mySeatNo);
    }

    /** 大厅开放房间 */
    public List<NmsRoomItemVO> openRooms(Long userId)
    {
        requireLogin(userId);
        expireStale();
        List<NmsRoomItemVO> rooms = roomMapper.selectOpenRooms(userId);
        fillSeats(rooms);
        rooms.forEach(room -> room.setMySeat(seatOf(room.getSeats(), userId)));
        return rooms;
    }

    /** 我参与的未结束房间 */
    public List<NmsRoomItemVO> myActiveRooms(Long userId)
    {
        requireLogin(userId);
        expireStale();
        List<NmsRoomItemVO> rooms = roomMapper.selectActiveByUser(userId);
        fillSeats(rooms);
        fillMyFlags(rooms, userId);
        return rooms;
    }

    /** 我的历史对局（已结算，分页） */
    public GamePageResult<NmsRoomItemVO> myHistory(Long userId, long pageNum, long pageSize)
    {
        requireLogin(userId);
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<NmsRoomItemVO> page = roomMapper.selectHistoryPage(new Page<>(safePageNum, safePageSize), userId);
        List<NmsRoomItemVO> rooms = new ArrayList<>(page.getRecords());
        fillSeats(rooms);
        fillMyFlags(rooms, userId);
        return new GamePageResult<>(rooms, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 房间动作记录（回放时间线） */
    public List<NmsMoveVO> roomMoves(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireMember(roomId, userId);
        List<NmsMoveVO> moves = moveMapper.selectByRoomAsc(roomId);
        Map<Integer, String> names = new HashMap<>();
        seatMapper.selectSeatsWithUser(roomId).forEach(seat ->
                names.put(seat.getSeatNo(), Boolean.TRUE.equals(seat.getIsBot())
                        ? NmsViewBuilder.botName(seat.getSeatNo()) : seat.getNickName()));
        moves.forEach(move -> move.setNickName(names.get(move.getSeatNo())));
        return moves;
    }

    /** 房间消息分页（旧→新阅读顺序） */
    public GamePageResult<NmsRoomMessageVO> listRoomMessages(Long userId, Long roomId, long pageNum, long pageSize)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireMember(roomId, userId);
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<NmsRoomMessageVO> page = messageMapper.selectRoomPage(new Page<>(safePageNum, safePageSize), roomId);
        List<NmsRoomMessageVO> records = new ArrayList<>(page.getRecords());
        java.util.Collections.reverse(records);
        return new GamePageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 发送对局内消息 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsRoomMessageVO sendRoomMessage(Long userId, Long roomId, String content)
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
        GameNmsRoomMessage message = new GameNmsRoomMessage();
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

    /** 再来一局：全员确认后自动建新房（同人数/座次/房主/机器人）直接开局 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public NmsRematchVO rematch(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameNmsRoom room = requireRoom(roomId);
            if (!GameNmsRoom.STATUS_SETTLED.equals(room.getStatus()))
            {
                throw new ServiceException("对局尚未结束");
            }
            GameNmsSeat mine = requireMySeat(roomId, userId);
            mine.setRematch(1);
            seatMapper.updateById(mine);
            List<GameNmsSeat> seats = listSeatEntities(roomId);
            NmsRematchVO vo = new NmsRematchVO();
            vo.setRoomId(roomId);
            vo.setAllSeats(seats.stream().map(GameNmsSeat::getSeatNo).toList());
            vo.setConfirmedSeats(seats.stream()
                    .filter(item -> item.getRematch() != null && item.getRematch() == 1)
                    .map(GameNmsSeat::getSeatNo).toList());
            boolean allConfirmed = seats.stream()
                    .allMatch(item -> item.getRematch() != null && item.getRematch() == 1);
            if (allConfirmed)
            {
                GameNmsRoom newRoom = new GameNmsRoom();
                newRoom.setRoomNo(generateRoomNo());
                newRoom.setGameType(TYPE_CODE);
                newRoom.setPlayerMode(room.getPlayerMode());
                newRoom.setBotLevel(room.getBotLevel());
                newRoom.setOwnerId(room.getOwnerId());
                newRoom.setAccessMode(room.getAccessMode());
                newRoom.setStatus(GameNmsRoom.STATUS_WAITING);
                newRoom.setRoundNo(0);
                newRoom.setStateVersion(0);
                newRoom.setMoveCount(0);
                if (roomMapper.insert(newRoom) != 1)
                {
                    throw new ServiceException("创建新对局失败，请稍后重试");
                }
                for (GameNmsSeat seat : seats)
                {
                    insertSeat(newRoom.getId(), seat.getSeatNo(), seat.getUserId(),
                            seat.getIsBot(), seat.getBotLevel());
                }
                startInternal(userId, newRoom.getId());
                vo.setNewRoomId(newRoom.getId());
            }
            return vo;
        }
    }

    // ==================== 快照构建 ====================

    /** 全员个人快照（动作结果推送） */
    private NmsOutcome buildOutcome(Long roomId, String eventAction, Long actorId, NmsGameState state)
    {
        GameNmsRoom room = requireRoom(roomId);
        List<GameNmsSeat> seats = listSeatEntities(roomId);
        List<NmsSeatVO> seatBases = buildSeatBases(roomId, seats);
        NmsOutcome outcome = new NmsOutcome();
        outcome.roomId = roomId;
        outcome.roomNo = room.getRoomNo();
        outcome.eventAction = eventAction;
        outcome.actorUserId = actorId;
        outcome.state = state;
        if (GameNmsRoom.STATUS_PLAYING.equals(room.getStatus()) || state.isFinished())
        {
            for (GameNmsSeat seat : seats)
            {
                if (seat.getIsBot() != null && seat.getIsBot() == 1)
                {
                    continue;
                }
                NmsStateVO vo = viewBuilder.forState(roomId, room.getRoomNo(), state, seatBases,
                        seat.getSeatNo());
                outcome.states.put(seat.getUserId(), vo);
                outcome.memberUserIds.add(seat.getUserId());
            }
            if (state.isFinished())
            {
                outcome.over = viewBuilder.overVo(roomId, room.getRoomNo(), state, seatBases);
            }
        }
        return outcome;
    }

    /** WAITING/终态房间的简版快照（无引擎态） */
    private NmsOutcome buildWaitingOutcome(Long roomId, String eventAction, Long actorId)
    {
        GameNmsRoom room = requireRoom(roomId);
        List<GameNmsSeat> seats = listSeatEntities(roomId);
        List<NmsSeatVO> seatBases = buildSeatBases(roomId, seats);
        NmsOutcome outcome = new NmsOutcome();
        outcome.roomId = roomId;
        outcome.roomNo = room.getRoomNo();
        outcome.eventAction = eventAction;
        outcome.actorUserId = actorId;
        for (GameNmsSeat seat : seats)
        {
            if (seat.getIsBot() != null && seat.getIsBot() == 1)
            {
                continue;
            }
            NmsStateVO vo = waitingOrFinishedState(room, seatBases, seat.getSeatNo());
            outcome.states.put(seat.getUserId(), vo);
            outcome.memberUserIds.add(seat.getUserId());
        }
        return outcome;
    }

    /** 终态（取消/流局）快照（无引擎态，仅成员列表） */
    private NmsOutcome buildFinishedOutcome(Long roomId, String eventAction, Long actorId, NmsOverVO over)
    {
        GameNmsRoom room = requireRoom(roomId);
        List<GameNmsSeat> seats = listSeatEntities(roomId);
        List<NmsSeatVO> seatBases = buildSeatBases(roomId, seats);
        NmsOutcome outcome = new NmsOutcome();
        outcome.roomId = roomId;
        outcome.roomNo = room.getRoomNo();
        outcome.eventAction = eventAction;
        outcome.actorUserId = actorId;
        outcome.over = over;
        for (GameNmsSeat seat : seats)
        {
            if (seat.getIsBot() != null && seat.getIsBot() == 1)
            {
                continue;
            }
            NmsStateVO vo = waitingOrFinishedState(room, seatBases, seat.getSeatNo());
            outcome.states.put(seat.getUserId(), vo);
            outcome.memberUserIds.add(seat.getUserId());
        }
        return outcome;
    }

    /** WAITING/终态房间简版状态 */
    private NmsStateVO waitingOrFinishedState(GameNmsRoom room, List<NmsSeatVO> seatBases, int viewerSeat)
    {
        NmsStateVO vo = new NmsStateVO();
        vo.setRoomId(room.getId());
        vo.setRoomNo(room.getRoomNo());
        vo.setGameType(TYPE_CODE);
        vo.setPlayerMode(room.getPlayerMode());
        vo.setBotLevel(room.getBotLevel());
        vo.setStatus(room.getStatus());
        vo.setRound(room.getRoundNo());
        vo.setServerTime(System.currentTimeMillis());
        vo.setOwnerId(room.getOwnerId());
        vo.setSeats(new ArrayList<>(seatBases));
        boolean member = viewerSeat >= 0;
        vo.setMySeat(member ? viewerSeat : null);
        if (GameNmsRoom.STATUS_SETTLED.equals(room.getStatus()) && member)
        {
            // 终局已结算：身份/胜负由座位冗余列补齐（一次查询建索引，避免逐座位全表扫）
            Map<Integer, GameNmsSeat> entityBySeat = new HashMap<>();
            for (GameNmsSeat entity : listSeatEntities(room.getId()))
            {
                entityBySeat.put(entity.getSeatNo(), entity);
            }
            for (NmsSeatVO seat : vo.getSeats())
            {
                GameNmsSeat entity = entityBySeat.get(seat.getSeatNo());
                if (entity != null)
                {
                    seat.setRole(entity.getRole());
                    seat.setAlive(entity.getAlive() != null && entity.getAlive() == 1);
                    seat.setIsWinner(entity.getIsWinner());
                }
            }
        }
        return vo;
    }

    private List<NmsSeatVO> buildSeatBases(Long roomId, List<GameNmsSeat> seats)
    {
        List<NmsSeatVO> withUser = seatMapper.selectSeatsWithUser(roomId);
        Map<Integer, NmsSeatVO> byNo = new TreeMap<>();
        for (GameNmsSeat seat : seats)
        {
            NmsSeatVO base = withUser.stream()
                    .filter(item -> item.getSeatNo() != null && item.getSeatNo().equals(seat.getSeatNo()))
                    .findFirst()
                    .orElseGet(() -> {
                        NmsSeatVO vo = new NmsSeatVO();
                        vo.setSeatNo(seat.getSeatNo());
                        vo.setUserId(seat.getUserId());
                        return vo;
                    });
            if (Boolean.TRUE.equals(base.getIsBot()))
            {
                base.setNickName(NmsViewBuilder.botName(seat.getSeatNo()));
                base.setAvatar(null);
            }
            byNo.put(seat.getSeatNo(), base);
        }
        return new ArrayList<>(byNo.values());
    }

    // ==================== 校验与辅助 ====================

    private void seatIn(Long userId, GameNmsRoom room)
    {
        if (!GameNmsRoom.STATUS_WAITING.equals(room.getStatus()))
        {
            throw new ServiceException("房间已开局或已结束，无法加入");
        }
        if (roomMapper.countActiveByUser(userId) >= MAX_ACTIVE_ROOMS
                && seatMapper.selectOne(seatMapper.seatQuery(room.getId(), userId)) == null)
        {
            throw new ServiceException("你参与的未结束牛马杀房间已达上限（" + MAX_ACTIVE_ROOMS + " 个）");
        }
        List<GameNmsSeat> seats = listSeatEntities(room.getId());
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
        insertSeat(room.getId(), freeSeat, userId, 0, null);
    }

    private void insertSeat(Long roomId, int seatNo, Long userId, int isBot, String botLevel)
    {
        GameNmsSeat seat = new GameNmsSeat();
        seat.setRoomId(roomId);
        seat.setSeatNo(seatNo);
        seat.setUserId(userId);
        seat.setIsBot(isBot);
        seat.setBotLevel(botLevel);
        seat.setAlive(1);
        seat.setIsWinner(0);
        seat.setRematch(0);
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

    private GameNmsRoom requireRoom(Long roomId)
    {
        GameNmsRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            throw new ServiceException("房间不存在");
        }
        return room;
    }

    private GameNmsSeat requireMySeat(Long roomId, Long userId)
    {
        GameNmsSeat seat = seatMapper.selectOne(seatMapper.seatQuery(roomId, userId));
        if (seat == null)
        {
            throw new ServiceException("你不在该房间内");
        }
        return seat;
    }

    private GameNmsSeat requireMember(Long roomId, Long userId)
    {
        return requireMySeat(roomId, userId);
    }

    private List<GameNmsSeat> listSeatEntities(Long roomId)
    {
        return seatMapper.selectList(new LambdaQueryWrapper<GameNmsSeat>()
                .eq(GameNmsSeat::getRoomId, roomId).orderByAsc(GameNmsSeat::getSeatNo));
    }

    private void requireTypeEnabled()
    {
        GameType type = typeMapper.selectById(TYPE_CODE);
        if (type == null || type.getEnabled() == null || type.getEnabled() != 1)
        {
            throw new ServiceException("牛马杀暂未开放");
        }
    }

    private String typeName()
    {
        GameType type = typeMapper.selectById(TYPE_CODE);
        return type == null ? "牛马杀" : type.getName();
    }

    private String normalizeBotLevel(String level)
    {
        if ("SIMPLE".equals(level) || "HARD".equals(level))
        {
            return level;
        }
        return "NORMAL";
    }

    private void cancelPendingInvites(Long roomId)
    {
        List<Long> inviteeIds = nmsInviteMapper.selectPendingInviteeIds(roomId);
        if (inviteeIds.isEmpty())
        {
            return;
        }
        nmsInviteMapper.cancelPendingByRoom(roomId);
        GameNmsRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            return;
        }
        for (Long inviteeId : inviteeIds)
        {
            List<GameInvite> invites = nmsInviteMapper.selectList(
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

    private void publishRoomEvents(GameNmsRoom room, Long actorId, String text)
    {
        for (GameNmsSeat seat : listSeatEntities(room.getId()))
        {
            if (Objects.equals(seat.getUserId(), actorId) || (seat.getIsBot() != null && seat.getIsBot() == 1))
            {
                continue;
            }
            eventPublisher.publishEvent(UserModifiedEvent.of(actorId, seat.getUserId(),
                    UserModifiedEvent.DOMAIN_NMS, room.getId(), text));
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
        return "N" + stamp + String.format("%4s", random).replace(' ', '0').toUpperCase();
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

    private int seatOf(List<NmsSeatVO> seats, Long userId)
    {
        return seats.stream()
                .filter(seat -> userId.equals(seat.getUserId()))
                .map(NmsSeatVO::getSeatNo)
                .findFirst().orElse(-1);
    }

    private void fillSeats(List<NmsRoomItemVO> rooms)
    {
        if (rooms.isEmpty())
        {
            return;
        }
        List<NmsSeatVO> seats = seatMapper.selectSeatsWithUserBatch(
                rooms.stream().map(NmsRoomItemVO::getRoomId).toList());
        Map<Long, List<NmsSeatVO>> byRoom = new HashMap<>();
        for (NmsSeatVO seat : seats)
        {
            if (Boolean.TRUE.equals(seat.getIsBot()))
            {
                seat.setNickName(NmsViewBuilder.botName(seat.getSeatNo() == null ? 0 : seat.getSeatNo()));
                seat.setAvatar(null);
            }
            byRoom.computeIfAbsent(seat.getRoomId(), key -> new ArrayList<>()).add(seat);
        }
        for (NmsRoomItemVO room : rooms)
        {
            room.setSeats(byRoom.getOrDefault(room.getRoomId(), List.of()));
            if (room.getResult() != null)
            {
                room.setResultLabel(switch (room.getResult())
                {
                    case "BOSS_WIN" -> "公司方胜利";
                    case "WORKER_WIN" -> "牛马员工胜利";
                    case "SPY_WIN" -> "商业间谍独胜";
                    default -> room.getResult();
                });
            }
        }
    }

    private void fillMyFlags(List<NmsRoomItemVO> rooms, Long userId)
    {
        for (NmsRoomItemVO room : rooms)
        {
            NmsSeatVO mine = room.getSeats() == null ? null : room.getSeats().stream()
                    .filter(seat -> userId.equals(seat.getUserId()))
                    .findFirst().orElse(null);
            room.setMySeat(mine == null ? -1 : mine.getSeatNo());
            room.setMyWinner(mine != null && mine.getIsWinner() != null && mine.getIsWinner() == 1);
            room.setMyRole(mine == null ? null : mine.getRole());
        }
    }

    // ==================== 序列化 ====================

    private String writeValue(NmsGameState state)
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

    private NmsGameState readState(String json)
    {
        try
        {
            return objectMapper.readValue(json, NmsGameState.class);
        }
        catch (Exception exception)
        {
            log.error("牛马杀状态快照反序列化失败：{}", exception.getMessage());
            throw new ServiceException("对局状态恢复失败，请联系管理员");
        }
    }

    private String phaseName(NmsGameState state)
    {
        return state.getPhase() == null ? null : state.getPhase().name();
    }

    private Integer currentSeatOf(NmsGameState state)
    {
        if (state.getAsk() != null)
        {
            return state.getAsk().getSeat();
        }
        if (state.getCollect() != null && !state.getCollect().getPending().isEmpty())
        {
            return state.getCollect().getPending().get(0);
        }
        return null;
    }

    private LocalDateTime deadlineOf(NmsGameState state)
    {
        long epoch = state.getAsk() != null ? state.getAsk().getDeadline()
                : (state.getCollect() != null ? state.getCollect().getDeadline() : 0);
        if (epoch <= 0)
        {
            return null;
        }
        return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(epoch),
                java.time.ZoneId.systemDefault());
    }
}
