package com.lxq.cloud.module.game.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.dto.InviteRequest;
import com.lxq.cloud.module.game.entity.GameInvite;
import com.lxq.cloud.module.game.entity.GameMove;
import com.lxq.cloud.module.game.entity.GameRoom;
import com.lxq.cloud.module.game.entity.GameRoomMessage;
import com.lxq.cloud.module.game.entity.GameType;
import com.lxq.cloud.module.game.enums.GameInviteStatus;
import com.lxq.cloud.module.game.enums.GameResult;
import com.lxq.cloud.module.game.enums.GameRoomStatus;
import com.lxq.cloud.module.game.enums.GameRuleColors;
import com.lxq.cloud.module.game.mapper.GameInviteMapper;
import com.lxq.cloud.module.game.mapper.GameMoveMapper;
import com.lxq.cloud.module.game.mapper.GameRoomMapper;
import com.lxq.cloud.module.game.mapper.GameRoomMessageMapper;
import com.lxq.cloud.module.game.mapper.GameTypeMapper;
import com.lxq.cloud.module.game.rule.GameRuleRegistry;
import com.lxq.cloud.module.game.rule.GameRuleService;
import com.lxq.cloud.module.game.rule.PlaceOutcome;
import com.lxq.cloud.module.game.rule.SimpleMove;
import com.lxq.cloud.module.game.vo.GameAcceptOutcomeVO;
import com.lxq.cloud.module.game.vo.GameInviteVO;
import com.lxq.cloud.module.game.vo.GameMoveMadeVO;
import com.lxq.cloud.module.game.vo.GameMoveOutcomeVO;
import com.lxq.cloud.module.game.vo.GameMoveVO;
import com.lxq.cloud.module.game.vo.GameOverVO;
import com.lxq.cloud.module.game.vo.GamePageResult;
import com.lxq.cloud.module.game.vo.GameRematchVO;
import com.lxq.cloud.module.game.vo.GameRoomEventVO;
import com.lxq.cloud.module.game.vo.GameRoomMessageVO;
import com.lxq.cloud.module.game.vo.GameRoomVO;
import com.lxq.cloud.module.game.vo.GameStartedVO;
import com.lxq.cloud.module.game.vo.GameTypeVO;
import com.lxq.cloud.module.game.vo.GameWatcherVO;
import com.lxq.common.core.event.GameInviteEvent;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * 对局房间服务（创建/邀请/开局/落子/认输/断线判胜/再来一局/详情/历史——游戏通用流程，
 * 规则细节全部委托 GameRuleService 策略，新增游戏零改动）。
 *
 * <p>服务端权威：归属、轮次、落子合法性、胜负全在本服务判定；当前棋盘不落库，
 * 由 game_move 重放（终局固化 final_board_json）。落子/再来一局按房间条带锁串行，
 * 配合 advanceTurn/finishRoom 的条件 UPDATE（WHERE status='PLAYING' AND current_turn=…）
 * 构成并发双保险。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GameRoomService
{
    /** 单人同时持有的未结束房间上限（防刷房） */
    private static final int MAX_ACTIVE_ROOMS = 3;

    /** 邀请有效期（分钟） */
    private static final int INVITE_TTL_MINUTES = 5;

    /** 未开局房间的惰性过期时长（小时） */
    private static final int STALE_ROOM_HOURS = 24;

    private static final int MAX_PAGE_SIZE = 50;

    private final GameTypeMapper typeMapper;

    private final GameRoomMapper roomMapper;

    private final GameMoveMapper moveMapper;

    private final GameInviteMapper inviteMapper;

    private final GameRoomMessageMapper roomMessageMapper;

    private final GameRuleRegistry ruleRegistry;

    private final GamePresenceService presenceService;

    private final GameUserStatService statService;

    private final ObjectMapper objectMapper;

    private final ApplicationEventPublisher eventPublisher;

    /** 房间条带锁（roomId 哈希取槽）：串行化同房间的落子/再来一局，避免重放与意愿判定的竞态 */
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

    // ==================== 类型与列表 ====================

    /** 启用的游戏类型（门户游戏中心卡片） */
    public List<GameTypeVO> listEnabledTypes()
    {
        return typeMapper.selectList(new LambdaQueryWrapper<GameType>()
                        .eq(GameType::getEnabled, 1)
                        .orderByAsc(GameType::getSort))
                .stream()
                .map(type -> {
                    GameTypeVO vo = new GameTypeVO();
                    vo.setTypeCode(type.getTypeCode());
                    vo.setName(type.getName());
                    vo.setDescription(type.getDescription());
                    return vo;
                })
                .toList();
    }

    /** 我收到的待处理邀请（过期邀请惰性关闭） */
    public List<GameInviteVO> pendingInvites(Long userId)
    {
        expireStale();
        return inviteMapper.selectPendingByInvitee(userId);
    }

    /** 我参与的历史对局（已终局） */
    public GamePageResult<GameRoomVO> myHistory(Long userId, String typeCode, long pageNum, long pageSize)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<GameRoomVO> page = roomMapper.selectHistoryPage(new Page<>(safePageNum, safePageSize),
                userId, normalize(typeCode));
        page.getRecords().forEach(record -> fillBoard(record, userId));
        return new GamePageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 我参与的未结束房间（大厅"进行中"） */
    public List<GameRoomVO> myActiveRooms(Long userId)
    {
        expireStale();
        List<GameRoomVO> rooms = roomMapper.selectActiveByUser(userId);
        List<Long> playingRoomIds = rooms.stream()
                .filter(room -> GameRoomStatus.isPlaying(room.getStatus()))
                .map(GameRoomVO::getRoomId)
                .toList();
        Map<Long, List<GameMove>> movesByRoom = playingRoomIds.isEmpty() ? Map.of()
                : moveMapper.selectBoardMovesByRooms(playingRoomIds).stream()
                        .collect(Collectors.groupingBy(GameMove::getRoomId));
        rooms.forEach(room -> fillBoard(room, userId, movesByRoom.getOrDefault(room.getRoomId(), List.of())));
        return rooms;
    }

    // ==================== 房间生命周期 ====================

    /** 创建房间（WAITING，等待发起邀请；房主后续执黑先行） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameRoomVO createRoom(Long userId, String typeCode)
    {
        requireLogin(userId);
        String code = normalize(typeCode);
        GameType type = typeMapper.selectById(code);
        if (type == null || type.getEnabled() == null || type.getEnabled() != 1)
        {
            throw new ServiceException("该游戏暂未开放");
        }
        GameRuleService rule = ruleRegistry.require(code);
        if (roomMapper.countActiveByUser(userId) >= MAX_ACTIVE_ROOMS)
        {
            throw new ServiceException("你名下未结束的房间已达上限（" + MAX_ACTIVE_ROOMS + " 个）");
        }
        GameRoom room = new GameRoom();
        room.setRoomNo(generateRoomNo());
        room.setGameType(code);
        room.setOwnerId(userId);
        room.setStatus(GameRoomStatus.WAITING.name());
        room.setBoardSize(rule.boardSize());
        room.setMoveCount(0);
        room.setRematchBlack(0);
        room.setRematchWhite(0);
        if (roomMapper.insert(room) != 1)
        {
            throw new ServiceException("创建房间失败，请稍后重试");
        }
        return detail(userId, room.getId());
    }

    /** 开放房间直接入座。机器人发布的空房间使用 ownerId=-2，首个进入者接管房主席位。 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameRoomVO joinRoom(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameRoom room = requireRoom(roomId);
            if (!GameRoomStatus.WAITING.name().equals(room.getStatus()))
            {
                throw new ServiceException("房间当前不可加入");
            }
            if (Objects.equals(room.getOwnerId(), userId)
                    || Objects.equals(room.getBlackPlayerId(), userId)
                    || Objects.equals(room.getWhitePlayerId(), userId))
            {
                return detail(userId, roomId);
            }
            if (Objects.equals(room.getOwnerId(), -2L))
            {
                roomMapper.claimBotOpenRoom(roomId, userId);
                room = requireRoom(roomId);
            }
            if (room.getWhitePlayerId() == null && room.getOwnerId() > 0
                    && !Objects.equals(room.getBlackPlayerId(), userId))
            {
                int firstTurn = ruleRegistry.require(room.getGameType()).firstMoveColor();
                if (roomMapper.joinOpenRoom(roomId, userId, firstTurn, LocalDateTime.now()) != 1)
                {
                    throw new ServiceException("房间已被其他玩家加入，请刷新");
                }
                inviteMapper.cancelPendingByRoom(roomId, LocalDateTime.now());
                return detail(userId, roomId);
            }
            return detail(userId, roomId);
        }
    }

    /** 将机器人代开的五子棋房间清空，首个通过开放链接进入的人接管房主和黑方席位。 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public void convertToBotOpenRoom(Long roomId)
    {
        requireValidId(roomId, "房间ID不合法");
        GameRoom room = requireRoom(roomId);
        if (!GameRoomStatus.WAITING.name().equals(room.getStatus()))
        {
            throw new ServiceException("房间当前不可转换");
        }
        if (roomMapper.clearForBotOpen(roomId) != 1)
        {
            throw new ServiceException("房间当前不可转换");
        }
    }

    /** 邀请好友对战。一个房间允许同时向多个用户发送邀请，首个接受者入座。 */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameInviteVO invite(Long userId, Long roomId, InviteRequest request)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        GameRoom room = requireRoom(roomId);
        if (!Objects.equals(room.getOwnerId(), userId))
        {
            throw new ServiceException("只有房主可以发送邀请");
        }
        if (!GameRoomStatus.isCancellable(room.getStatus()))
        {
            throw new ServiceException("房间当前状态不可发送邀请");
        }
        Long inviteeId = request.getInviteeId();
        if (Objects.equals(inviteeId, userId))
        {
            throw new ServiceException("不能邀请自己对战");
        }
        if (roomMapper.selectAvailableUserId(inviteeId) == null)
        {
            throw new ServiceException("受邀用户不存在或不可用");
        }
        expireStaleInvites();
        // 先读取兼容旧实现的房间级待处理邀请，再精确检查当前受邀人，保留多用户并发邀请能力。
        GameInvite latestPending = inviteMapper.selectPendingByRoom(roomId);
        GameInvite existing = latestPending != null && Objects.equals(latestPending.getInviteeId(), inviteeId)
                ? latestPending : (latestPending == null ? null : inviteMapper.selectPendingByRoomAndInvitee(roomId, inviteeId));
        if (existing != null)
        {
            throw new ServiceException("已向该用户发出邀请，请等待对方响应");
        }
        GameInvite invite = new GameInvite();
        invite.setRoomId(roomId);
        invite.setGameType(room.getGameType());
        invite.setInviterId(userId);
        invite.setInviteeId(inviteeId);
        invite.setStatus(GameInviteStatus.PENDING.name());
        invite.setExpireTime(LocalDateTime.now().plusMinutes(INVITE_TTL_MINUTES));
        if (inviteMapper.insert(invite) != 1)
        {
            throw new ServiceException("发送邀请失败，请稍后重试");
        }
        room.setStatus(GameRoomStatus.INVITING.name());
        roomMapper.updateById(room);
        // 铃铛通知走 game-invite 域（relatedId=inviteId，前端点击跳大厅处理）；
        // 同事务发布卡片事件：im 侧 AFTER_COMMIT 在双方单聊会话落 msgType=7 对局邀请卡片（持久化）
        eventPublisher.publishEvent(UserModifiedEvent.of(userId, inviteeId, UserModifiedEvent.DOMAIN_GAME_INVITE,
                invite.getId(), "邀请你进行一局「" + typeName(room.getGameType()) + "」对战（房间 " + room.getRoomNo() + "）"));
        eventPublisher.publishEvent(new GameInviteEvent(invite.getId(), roomId, room.getRoomNo(),
                room.getGameType(), typeName(room.getGameType()), userId, inviteeId,
                GameInviteEvent.STATUS_PENDING));
        return inviteMapper.selectPendingByInvitee(inviteeId).stream()
                .filter(item -> Objects.equals(item.getId(), invite.getId()))
                .findFirst()
                .orElseGet(() -> GameInviteVO.from(invite));
    }

    /** 接受邀请：即自动开局（房主执黑，受邀执白） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameAcceptOutcomeVO acceptInvite(Long userId, Long inviteId)
    {
        requireLogin(userId);
        requireValidId(inviteId, "邀请ID不合法");
        expireStaleInvites();
        GameInvite invite = inviteMapper.selectById(inviteId);
        if (invite == null || !Objects.equals(invite.getInviteeId(), userId))
        {
            throw new ServiceException("邀请不存在");
        }
        if (!GameInviteStatus.PENDING.name().equals(invite.getStatus()))
        {
            throw new ServiceException("邀请已被处理或已过期");
        }
        GameRoom room = requireRoom(invite.getRoomId());
        if (!GameRoomStatus.INVITING.name().equals(room.getStatus())
                || !Objects.equals(room.getOwnerId(), invite.getInviterId()))
        {
            invite.setStatus(GameInviteStatus.EXPIRED.name());
            inviteMapper.updateById(invite);
            throw new ServiceException("邀请已失效");
        }
        LocalDateTime now = LocalDateTime.now();
        invite.setStatus(GameInviteStatus.ACCEPTED.name());
        inviteMapper.updateById(invite);
        int firstTurn = ruleRegistry.require(room.getGameType()).firstMoveColor();
        int updated = roomMapper.acceptStart(room.getId(), invite.getInviterId(), userId, firstTurn, now);
        if (updated != 1)
        {
            throw new ServiceException("开局失败，房间状态已变化，请刷新");
        }
        // 首个接受者入座后，其他尚未响应的邀请全部失效，避免同一 2 人房被重复接受。
        inviteMapper.cancelPendingByRoom(room.getId(), LocalDateTime.now());
        // game 域通知 relatedId=roomId（铃铛点击直达对局房间）
        eventPublisher.publishEvent(UserModifiedEvent.of(userId, invite.getInviterId(),
                UserModifiedEvent.DOMAIN_GAME, room.getId(),
                "接受了你的「" + typeName(room.getGameType()) + "」对战邀请（房间 " + room.getRoomNo() + "）"));
        eventPublisher.publishEvent(new GameInviteEvent(invite.getId(), room.getId(), room.getRoomNo(),
                room.getGameType(), typeName(room.getGameType()), invite.getInviterId(), userId,
                GameInviteEvent.STATUS_ACCEPTED));

        GameAcceptOutcomeVO outcome = new GameAcceptOutcomeVO();
        outcome.setRoom(detail(userId, room.getId()));
        GameRoom fresh = requireRoom(room.getId());
        outcome.setStarted(buildStarted(fresh));
        return outcome;
    }

    /** 拒绝邀请：房间回到 WAITING（房主可再邀他人） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public void rejectInvite(Long userId, Long inviteId)
    {
        requireLogin(userId);
        requireValidId(inviteId, "邀请ID不合法");
        expireStaleInvites();
        GameInvite invite = inviteMapper.selectById(inviteId);
        if (invite == null || !Objects.equals(invite.getInviteeId(), userId))
        {
            throw new ServiceException("邀请不存在");
        }
        if (!GameInviteStatus.PENDING.name().equals(invite.getStatus()))
        {
            throw new ServiceException("邀请已被处理或已过期");
        }
        invite.setStatus(GameInviteStatus.REJECTED.name());
        inviteMapper.updateById(invite);
        if (inviteMapper.countPendingByRoom(invite.getRoomId()) == 0)
        {
            roomMapper.backToWaiting(invite.getRoomId());
        }
        GameRoom room = requireRoom(invite.getRoomId());
        eventPublisher.publishEvent(UserModifiedEvent.of(userId, invite.getInviterId(),
                UserModifiedEvent.DOMAIN_GAME, room.getId(), "拒绝了你的对战邀请"));
        eventPublisher.publishEvent(new GameInviteEvent(invite.getId(), invite.getRoomId(), room.getRoomNo(),
                room.getGameType(), typeName(room.getGameType()), invite.getInviterId(), userId,
                GameInviteEvent.STATUS_REJECTED));
    }

    /** 房主取消未开局的房间（关联待响应邀请一并取消） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameRoomEventVO cancelRoom(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        GameRoom room = requireRoom(roomId);
        if (!Objects.equals(room.getOwnerId(), userId))
        {
            throw new ServiceException("只有房主可以取消房间");
        }
        if (!GameRoomStatus.isCancellable(room.getStatus()))
        {
            throw new ServiceException("对局已开始或已结束，无法取消");
        }
        room.setStatus(GameRoomStatus.CANCELED.name());
        roomMapper.updateById(room);
        GameInvite pending = inviteMapper.selectPendingByRoom(roomId);
        Long notifyUserId = pending == null ? null : pending.getInviteeId();
        inviteMapper.cancelPendingByRoom(roomId, LocalDateTime.now());
        GameRoomEventVO event = buildRoomEvent(room, "canceled", userId);
        event.setTargetUserId(notifyUserId);
        if (pending != null)
        {
            // 邀请卡片状态同步为已取消（接收方视角卡片不再显示"待响应"）
            eventPublisher.publishEvent(new GameInviteEvent(pending.getId(), roomId, room.getRoomNo(),
                    room.getGameType(), typeName(room.getGameType()), userId, notifyUserId,
                    GameInviteEvent.STATUS_CANCELED));
        }
        return event;
    }

    // ==================== 对局进行 ====================

    /** 落子（REST/WS 双入口共用；轮次与合法性校验、胜负判定、终局固化一体完成） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameMoveOutcomeVO move(Long userId, Long roomId, Integer x, Integer y)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        if (x == null || y == null || x < 0 || y < 0)
        {
            throw new ServiceException("落子坐标不合法");
        }
        synchronized (lockFor(roomId))
        {
            GameRoom room = requirePlayingRoom(roomId, userId);
            int myColor = colorOf(room, userId);
            if (!Objects.equals(room.getCurrentTurn(), myColor))
            {
                throw new ServiceException("还没轮到你落子");
            }
            GameRuleService rule = ruleRegistry.require(room.getGameType());
            List<GameMove> moves = moveMapper.selectByRoomAsc(roomId);
            String boardJson = rule.replayBoardJson(toSimpleMoves(moves));
            PlaceOutcome outcome = rule.place(boardJson, x, y, myColor);

            GameMove move = new GameMove();
            move.setRoomId(roomId);
            move.setPlayerId(userId);
            move.setColor(myColor);
            move.setX(x);
            move.setY(y);
            move.setMoveNo(moves.size() + 1);
            if (moveMapper.insert(move) != 1)
            {
                throw new ServiceException("落子失败，请稍后重试");
            }

            GameMoveOutcomeVO result = new GameMoveOutcomeVO();
            GameMoveMadeVO made = new GameMoveMadeVO();
            made.setRoomId(roomId);
            made.setGameType(room.getGameType());
            made.setBlackPlayerId(room.getBlackPlayerId());
            made.setWhitePlayerId(room.getWhitePlayerId());
            made.setMove(GameMoveVO.from(move));
            made.setMoveCount(move.getMoveNo());
            result.setMade(made);

            if (outcome.win() || outcome.draw())
            {
                GameResult gameResult = outcome.draw() ? GameResult.DRAW
                        : (myColor == GameRuleColors.BLACK ? GameResult.BLACK_WIN : GameResult.WHITE_WIN);
                Long winnerId = outcome.draw() ? null : userId;
                finishRoom(room, gameResult, winnerId, outcome.boardJson(), move.getMoveNo());
                made.setCurrentTurn(null);
                result.setOver(buildGameOver(requireRoom(roomId)));
                publishGameOverNotification(requireRoom(roomId), userId);
            }
            else
            {
                int nextTurn = myColor == GameRuleColors.BLACK ? GameRuleColors.WHITE : GameRuleColors.BLACK;
                if (roomMapper.advanceTurn(roomId, myColor, nextTurn, move.getMoveNo()) != 1)
                {
                    throw new ServiceException("落子失败，请刷新后重试");
                }
                made.setCurrentTurn(nextTurn);
            }
            return result;
        }
    }

    /** 认输（对方胜） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameOverVO resign(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        GameRoom room = requirePlayingRoom(roomId, userId);
        int myColor = colorOf(room, userId);
        GameResult result = myColor == GameRuleColors.BLACK ? GameResult.BLACK_RESIGN : GameResult.WHITE_RESIGN;
        Long opponentId = opponentOf(room, userId);
        String finalBoard = ruleRegistry.require(room.getGameType())
                .replayBoardJson(toSimpleMoves(moveMapper.selectByRoomAsc(roomId)));
        finishRoom(room, result, opponentId, finalBoard, room.getMoveCount());
        publishGameOverNotification(requireRoom(roomId), userId);
        return buildGameOver(requireRoom(roomId));
    }

    /** 断线判胜申请：对方 game WS 全端断开且超过阈值才允许（服务端按 Redis 离线时间戳权威校验） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameOverVO claimTimeout(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        GameRoom room = requirePlayingRoom(roomId, userId);
        Long opponentId = opponentOf(room, userId);
        if (!presenceService.isOfflineBeyondThreshold(opponentId))
        {
            throw new ServiceException("对方离线时长不足（需超过 " + presenceService.thresholdSeconds() + " 秒），无法判胜");
        }
        int opponentColor = colorOf(room, opponentId);
        GameResult result = opponentColor == GameRuleColors.BLACK ? GameResult.BLACK_TIMEOUT : GameResult.WHITE_TIMEOUT;
        String finalBoard = ruleRegistry.require(room.getGameType())
                .replayBoardJson(toSimpleMoves(moveMapper.selectByRoomAsc(roomId)));
        finishRoom(room, result, userId, finalBoard, room.getMoveCount());
        publishGameOverNotification(requireRoom(roomId), userId);
        return buildGameOver(requireRoom(roomId));
    }

    /** 再来一局：双方都在终局房间确认后，自动创建新房（黑白互换）并直达 PLAYING */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameRematchVO rematch(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        synchronized (lockFor(roomId))
        {
            GameRoom room = requireRoom(roomId);
            if (!GameRoomStatus.FINISHED.name().equals(room.getStatus()))
            {
                throw new ServiceException("对局尚未结束");
            }
            int myColor = colorOf(room, userId);
            if (myColor == 0)
            {
                throw new ServiceException("只有对局双方可以发起再来一局");
            }
            roomMapper.markRematch(roomId,
                    myColor == GameRuleColors.BLACK ? 1 : 0,
                    myColor == GameRuleColors.WHITE ? 1 : 0);
            GameRoom fresh = requireRoom(roomId);
            GameRematchVO vo = new GameRematchVO();
            vo.setRoomId(roomId);
            vo.setGameType(fresh.getGameType());
            vo.setBlackPlayerId(fresh.getBlackPlayerId());
            vo.setWhitePlayerId(fresh.getWhitePlayerId());
            vo.setRematchBlack(fresh.getRematchBlack());
            vo.setRematchWhite(fresh.getRematchWhite());
            if (fresh.getRematchBlack() == 1 && fresh.getRematchWhite() == 1)
            {
                GameRoom newRoom = new GameRoom();
                newRoom.setRoomNo(generateRoomNo());
                newRoom.setGameType(fresh.getGameType());
                newRoom.setOwnerId(fresh.getOwnerId());
                // 黑白互换：原执黑者新房执白
                newRoom.setBlackPlayerId(fresh.getWhitePlayerId());
                newRoom.setWhitePlayerId(fresh.getBlackPlayerId());
                newRoom.setStatus(GameRoomStatus.PLAYING.name());
                newRoom.setBoardSize(fresh.getBoardSize());
                newRoom.setCurrentTurn(ruleRegistry.require(fresh.getGameType()).firstMoveColor());
                newRoom.setMoveCount(0);
                newRoom.setRematchBlack(0);
                newRoom.setRematchWhite(0);
                newRoom.setStartTime(LocalDateTime.now());
                if (roomMapper.insert(newRoom) != 1)
                {
                    throw new ServiceException("创建新对局失败，请稍后重试");
                }
                vo.setNewRoomId(newRoom.getId());
            }
            return vo;
        }
    }

    // ==================== 详情与校验入口 ====================

    /**
     * 房间详情（board 按状态取终局固化或重放）。访问权：对局双方/房主全状态可见；
     * 其他人（观战者）仅 PLAYING/FINISHED 可见（myColor=0 观战视角）。
     */
    public GameRoomVO detail(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        GameRoomVO view = requireViewableRoom(userId, roomId);
        fillBoard(view, userId);
        return view;
    }

    /** 房间落子记录（访问权同 detail：双方全状态，观战者仅进行中/已终局） */
    public List<GameMoveVO> roomMoves(Long userId, Long roomId)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireViewableRoom(userId, roomId);
        return moveMapper.selectByRoomAsc(roomId).stream().map(GameMoveVO::from).toList();
    }

    /** 观战大厅：全部进行中对局分页（watcherCount 由 controller 按 WS 注册表填充） */
    public GamePageResult<GameRoomVO> liveRooms(long pageNum, long pageSize)
    {
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<GameRoomVO> page = roomMapper.selectLivePage(new Page<>(safePageNum, safePageSize));
        page.getRecords().forEach(room -> {
            room.setMyColor(0);
            room.setBoard(emptyBoard(room.getBoardSize()));
        });
        return new GamePageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 房间是否可被该用户观战订阅（PLAYING/FINISHED；双方恒可） */
    public boolean watchable(Long roomId)
    {
        if (roomId == null || roomId <= 0)
        {
            return false;
        }
        GameRoom room = roomMapper.selectById(roomId);
        return room != null && (GameRoomStatus.isPlaying(room.getStatus())
                || GameRoomStatus.FINISHED.name().equals(room.getStatus()));
    }

    /** 观战名单：按在线订阅用户 ID 集合查昵称/头像（IDs 由 WS 注册表提供，service 不依赖 WS 设施） */
    public List<GameWatcherVO> listWatcherUsers(Long userId, Long roomId, java.util.Collection<Long> watcherUserIds)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireViewableRoom(userId, roomId);
        if (watcherUserIds == null || watcherUserIds.isEmpty())
        {
            return List.of();
        }
        return roomMapper.selectWatcherUsers(watcherUserIds);
    }

    // ==================== 对局内聊天（26 号脚本 game_room_message，双方+观战者） ====================

    /** 房间消息分页（旧→新阅读顺序） */
    public GamePageResult<GameRoomMessageVO> listRoomMessages(Long userId, Long roomId, long pageNum, long pageSize)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireViewableRoom(userId, roomId);
        long safePageNum = Math.max(1, pageNum);
        long safePageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        Page<GameRoomMessageVO> page = roomMessageMapper.selectRoomPage(new Page<>(safePageNum, safePageSize), roomId);
        List<GameRoomMessageVO> records = new ArrayList<>(page.getRecords());
        java.util.Collections.reverse(records);
        return new GamePageResult<>(records, page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    /** 发送对局内消息（进入房间即可发：对局方/观战者/终局后查看者；推送由入口层触发） */
    @Transactional(value = "gameTransactionManager", rollbackFor = Exception.class)
    public GameRoomMessageVO sendRoomMessage(Long userId, Long roomId, String content)
    {
        requireLogin(userId);
        requireValidId(roomId, "房间ID不合法");
        requireViewableRoom(userId, roomId);
        String text = content == null ? "" : content.strip();
        if (text.isEmpty())
        {
            throw new ServiceException("消息内容不能为空");
        }
        if (text.length() > 500)
        {
            throw new ServiceException("消息内容不能超过500个字符");
        }
        GameRoomMessage message = new GameRoomMessage();
        message.setRoomId(roomId);
        message.setSenderId(userId);
        message.setContent(text);
        if (roomMessageMapper.insert(message) != 1)
        {
            throw new ServiceException("消息发送失败，请稍后重试");
        }
        return roomMessageMapper.selectRoomPage(new Page<>(1, 1), roomId).getRecords().stream()
                .filter(item -> Objects.equals(item.getId(), message.getId()))
                .findFirst()
                .orElseThrow(() -> new ServiceException("消息发送失败，请稍后重试"));
    }

    // ==================== 私有辅助 ====================

    private GameRoom requireRoom(Long roomId)
    {
        GameRoom room = roomMapper.selectById(roomId);
        if (room == null)
        {
            throw new ServiceException("房间不存在");
        }
        return room;
    }

    /** 只读查房间实体（不存在返回 null；推送目标等内部使用） */
    public GameRoom findRoom(Long roomId)
    {
        if (roomId == null || roomId <= 0)
        {
            return null;
        }
        return roomMapper.selectById(roomId);
    }

    /** 房间可见性：双方/房主全状态；其他人仅 PLAYING/FINISHED（观战）；
     * INVITING 例外放行"本人是待响应邀请受邀人"（聊天卡片/通知点击进入房间页自动接受的开局前提，
     * 此时黑白尚未落定，受邀人不在参与者集合里） */
    private GameRoomVO requireViewableRoom(Long userId, Long roomId)
    {
        GameRoomVO view = roomMapper.selectRoomDetail(roomId);
        if (view == null)
        {
            throw new ServiceException("房间不存在");
        }
        if (!isParticipant(view, userId))
        {
            boolean open = GameRoomStatus.isPlaying(view.getStatus())
                    || GameRoomStatus.FINISHED.name().equals(view.getStatus());
            if (!open)
            {
                open = GameRoomStatus.INVITING.name().equals(view.getStatus())
                        && isPendingInvitee(roomId, userId);
            }
            if (!open)
            {
                throw new ServiceException("无权查看该房间");
            }
        }
        return view;
    }

    /** 该用户是否为该房间当前待响应邀请的受邀人 */
    private boolean isPendingInvitee(Long roomId, Long userId)
    {
        GameInvite pending = inviteMapper.selectPendingByRoomAndInvitee(roomId, userId);
        return pending != null && Objects.equals(pending.getInviteeId(), userId);
    }

    private GameRoom requirePlayingRoom(Long roomId, Long userId)
    {
        GameRoom room = requireRoom(roomId);
        if (!GameRoomStatus.isPlaying(room.getStatus()))
        {
            throw new ServiceException("对局未在进行中");
        }
        if (colorOf(room, userId) == 0)
        {
            throw new ServiceException("你不是本局对局方");
        }
        return room;
    }

    private int colorOf(GameRoom room, Long userId)
    {
        if (Objects.equals(room.getBlackPlayerId(), userId))
        {
            return GameRuleColors.BLACK;
        }
        if (Objects.equals(room.getWhitePlayerId(), userId))
        {
            return GameRuleColors.WHITE;
        }
        return 0;
    }

    private Long opponentOf(GameRoom room, Long userId)
    {
        if (Objects.equals(room.getBlackPlayerId(), userId))
        {
            return room.getWhitePlayerId();
        }
        if (Objects.equals(room.getWhitePlayerId(), userId))
        {
            return room.getBlackPlayerId();
        }
        throw new ServiceException("你不是本局对局方");
    }

    private boolean isParticipant(GameRoomVO view, Long userId)
    {
        return Objects.equals(view.getOwnerId(), userId)
                || Objects.equals(view.getBlackPlayerId(), userId)
                || Objects.equals(view.getWhitePlayerId(), userId);
    }

    /** 终局固化（条件 UPDATE 防重复终局；失败视为状态竞态，抛错回滚） */
    private void finishRoom(GameRoom room, GameResult result, Long winnerId, String finalBoardJson, int moveCount)
    {
        if (roomMapper.finishRoom(room.getId(), result.name(), winnerId, LocalDateTime.now(),
                finalBoardJson, moveCount) != 1)
        {
            throw new ServiceException("对局状态已变化，请刷新");
        }
        // 战绩统计（27 号脚本 game_user_stat；胜负各计一次，平局只计场次；历史对局由 27 号脚本回填）
        statService.recordGomokuOutcome(room.getGameType(), room.getBlackPlayerId(),
                room.getWhitePlayerId(), winnerId);
    }

    /**
     * 终局站内通知对手（发起终局的一方正在房间里看着结果，不通知本人；
     * NotifyEventListener 会过滤 actor==target 的事件，故只发 actor→对手一条）。
     */
    private void publishGameOverNotification(GameRoom finished, Long actorId)
    {
        Long opponentId = opponentOf(finished, actorId);
        if (opponentId == null)
        {
            return;
        }
        GameResult result = GameResult.valueOf(finished.getResult());
        String roomText = "（房间 " + finished.getRoomNo() + "，" + result.label() + "）";
        eventPublisher.publishEvent(UserModifiedEvent.of(actorId, opponentId, UserModifiedEvent.DOMAIN_GAME,
                finished.getId(), "你们的一局「" + typeName(finished.getGameType()) + "」已结束" + roomText));
    }

    private GameOverVO buildGameOver(GameRoom finished)
    {
        GameRoomVO view = roomMapper.selectRoomDetail(finished.getId());
        GameOverVO vo = new GameOverVO();
        vo.setRoomId(finished.getId());
        vo.setRoomNo(finished.getRoomNo());
        vo.setGameType(finished.getGameType());
        vo.setBlackPlayerId(finished.getBlackPlayerId());
        vo.setWhitePlayerId(finished.getWhitePlayerId());
        vo.setResult(finished.getResult());
        vo.setResultLabel(GameResult.valueOf(finished.getResult()).label());
        vo.setWinnerId(finished.getWinnerId());
        if (view != null && finished.getWinnerId() != null)
        {
            vo.setWinnerNickName(Objects.equals(finished.getWinnerId(), view.getBlackPlayerId())
                    ? view.getBlackNickName() : view.getWhiteNickName());
        }
        vo.setMoveCount(finished.getMoveCount());
        vo.setEndTime(finished.getEndTime());
        vo.setFinalBoard(parseBoard(finished.getFinalBoardJson()));
        return vo;
    }

    private GameStartedVO buildStarted(GameRoom room)
    {
        GameStartedVO started = new GameStartedVO();
        started.setRoomId(room.getId());
        started.setRoomNo(room.getRoomNo());
        started.setGameType(room.getGameType());
        started.setOwnerId(room.getOwnerId());
        started.setBlackPlayerId(room.getBlackPlayerId());
        started.setWhitePlayerId(room.getWhitePlayerId());
        started.setBoardSize(room.getBoardSize());
        started.setCurrentTurn(room.getCurrentTurn());
        started.setStartTime(room.getStartTime());
        return started;
    }

    private GameRoomEventVO buildRoomEvent(GameRoom room, String action, Long actorId)
    {
        GameRoomEventVO event = new GameRoomEventVO();
        event.setRoomId(room.getId());
        event.setRoomNo(room.getRoomNo());
        event.setGameType(room.getGameType());
        event.setAction(action);
        event.setActorId(actorId);
        event.setOccurredAt(LocalDateTime.now());
        return event;
    }

    /** 填充棋盘与我的棋色（终局取固化 JSON，进行中由落子重放） */
    private void fillBoard(GameRoomVO view, Long viewerId)
    {
        List<GameMove> moves = GameRoomStatus.isPlaying(view.getStatus())
                ? moveMapper.selectByRoomAsc(view.getRoomId()) : List.of();
        fillBoard(view, viewerId, moves);
    }

    private void fillBoard(GameRoomVO view, Long viewerId, List<GameMove> moves)
    {
        view.setMyColor(colorOf(view, viewerId));
        if (GameRoomStatus.FINISHED.name().equals(view.getStatus()))
        {
            view.setBoard(parseBoard(view.getFinalBoardJson()));
            return;
        }
        if (GameRoomStatus.PLAYING.name().equals(view.getStatus()))
        {
            view.setBoard(parseBoard(ruleRegistry.require(view.getGameType()).replayBoardJson(toSimpleMoves(moves))));
            return;
        }
        view.setBoard(emptyBoard(view.getBoardSize()));
    }

    private int colorOf(GameRoomVO view, Long userId)
    {
        if (Objects.equals(view.getBlackPlayerId(), userId))
        {
            return GameRuleColors.BLACK;
        }
        if (Objects.equals(view.getWhitePlayerId(), userId))
        {
            return GameRuleColors.WHITE;
        }
        return 0;
    }

    private List<List<Integer>> parseBoard(String boardJson)
    {
        if (boardJson == null || boardJson.isBlank())
        {
            return List.of();
        }
        try
        {
            return objectMapper.readValue(boardJson,
                    objectMapper.getTypeFactory().constructCollectionType(List.class,
                            objectMapper.getTypeFactory().constructCollectionType(List.class, Integer.class)));
        }
        catch (Exception exception)
        {
            log.warn("棋盘 JSON 解析失败：{}", exception.getMessage());
            return List.of();
        }
    }

    private List<List<Integer>> emptyBoard(Integer boardSize)
    {
        int size = boardSize == null ? 15 : boardSize;
        List<List<Integer>> board = new ArrayList<>(size);
        for (int i = 0; i < size; i++)
        {
            List<Integer> row = new ArrayList<>(size);
            for (int j = 0; j < size; j++)
            {
                row.add(0);
            }
            board.add(row);
        }
        return board;
    }

    private List<SimpleMove> toSimpleMoves(List<GameMove> moves)
    {
        return moves.stream()
                .map(move -> new SimpleMove(move.getX(), move.getY(), move.getColor()))
                .toList();
    }

    /** 房间号：G + yyMMddHHmmss + 4 位 base36 随机（碰撞概率可忽略；唯一键兜底） */
    private String generateRoomNo()
    {
        LocalDateTime now = LocalDateTime.now();
        String stamp = String.format("%02d%02d%02d%02d%02d%02d",
                now.getYear() % 100, now.getMonthValue(), now.getDayOfMonth(),
                now.getHour(), now.getMinute(), now.getSecond());
        String random = Integer.toString(ThreadLocalRandom.current().nextInt(0, 36 * 36 * 36 * 36), 36);
        return "G" + stamp + String.format("%4s", random).replace(' ', '0').toUpperCase();
    }

    private String typeName(String typeCode)
    {
        GameType type = typeMapper.selectById(typeCode);
        return type == null ? typeCode : type.getName();
    }

    /** 惰性过期：关闭过期邀请 + 长期无人响应的未开局房间 */
    private void expireStale()
    {
        expireStaleInvites();
        roomMapper.expireStaleRooms(LocalDateTime.now().minusHours(STALE_ROOM_HOURS));
    }

    public void expireBotOpenRooms()
    {
        roomMapper.expireBotOpenRooms(LocalDateTime.now().minusMinutes(5));
    }

    private void expireStaleInvites()
    {
        inviteMapper.expireStaleInvites();
    }

    private String normalize(String value)
    {
        if (value == null)
        {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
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
