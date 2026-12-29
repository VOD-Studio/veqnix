package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.dto.DdzActionRequest;
import com.lxq.cloud.module.game.entity.GameDdzRoom;
import com.lxq.cloud.module.game.enums.DdzRoomStatus;
import com.lxq.cloud.module.game.vo.DdzActionOutcome;
import com.lxq.cloud.module.game.vo.DdzInviteVO;
import com.lxq.cloud.module.game.vo.DdzRematchVO;
import com.lxq.cloud.module.game.vo.DdzRoomMessageVO;
import com.lxq.cloud.module.game.vo.DdzStateVO;
import com.lxq.cloud.module.game.vo.GameRoomEventVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.lxq.common.core.event.BackendActivated;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 斗地主实时协调器（REST/WS/超时定时器三入口共用的"事务提交后"动作分发：
 * 快照推送 + 结算推送 + 超时定时器重挂/清理 + 房间事件）。
 *
 * <p>超时机制：deadline 落库（game_ddz_room.deadline），内存 ScheduledExecutorService
 * 定时触发 roomService.autoAct（与用户动作竞争同一把条带锁与同一条条件 UPDATE）；
 * 服务重启经 BackendActivated 扫描 BIDDING/PLAYING 房间重挂——已过期的立即补执行。
 * 单实例假设与 GameSessionRegistry 一致（多实例化需照 im 的 Redis Pub/Sub 模式改造）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DdzRealtimeService
{
    // 切流到接管之间的新动作已落库，接管时按最新状态统一恢复。
    private volatile boolean timersEnabled;

    /** 超时任务的额外宽限（毫秒）：让"恰好压线"的用户动作先落库 */
    private static final long TIMEOUT_GRACE_MS = 500;

    private final DdzRoomService roomService;

    private final DdzPushService pushService;

    private final ScheduledExecutorService timeoutScheduler = Executors.newScheduledThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "ddz-timeout");
        thread.setDaemon(true);
        return thread;
    });

    /** roomId → 挂起的超时任务（动作推进时重挂，终局时清理） */
    private final Map<Long, ScheduledFuture<?>> timeoutTasks = new ConcurrentHashMap<>();

    // ==================== 三入口共用编排 ====================

    /** 创建房间（创建者收到自己的 WAITING 快照） */
    public DdzActionOutcome createRoom(Long userId, Integer playerMode, String accessMode, Integer rounds)
    {
        DdzActionOutcome outcome = roomService.createRoom(userId, playerMode, accessMode, rounds);
        dispatch(outcome);
        return outcome;
    }

    /** 按房间号加入 */
    public DdzActionOutcome joinByNo(Long userId, String roomNo)
    {
        DdzActionOutcome outcome = roomService.joinByNo(userId, roomNo);
        dispatch(outcome);
        return outcome;
    }

    /** 大厅加入/邀请接受入座（满员自动开局；全员收新快照） */
    public DdzActionOutcome joinRoom(Long userId, Long roomId)
    {
        return joinRoom(userId, roomId, false);
    }

    public DdzActionOutcome joinRoom(Long userId, Long roomId, boolean viaLink)
    {
        DdzActionOutcome outcome = roomService.joinRoom(userId, roomId, viaLink);
        dispatch(outcome);
        return outcome;
    }

    public void convertToBotOpenRoom(Long roomId) { roomService.convertToBotOpenRoom(roomId); }

    public DdzActionOutcome acceptInvite(Long userId, Long inviteId)
    {
        DdzActionOutcome outcome = roomService.acceptInvite(userId, inviteId);
        dispatch(outcome);
        if (outcome.getNotifyUserId() != null)
        {
            pushService.pushInviteHandled(outcome.getNotifyUserId(),
                    buildEvent(outcome, "invite_accepted", userId));
        }
        return outcome;
    }

    /** 退出/取消/流局（全员收 room.updated + 终态快照） */
    public DdzActionOutcome leaveRoom(Long userId, Long roomId)
    {
        DdzActionOutcome outcome = roomService.leaveRoom(userId, roomId);
        dispatch(outcome);
        return outcome;
    }

    public DdzActionOutcome cancelRoom(Long userId, Long roomId)
    {
        DdzActionOutcome outcome = roomService.cancelRoom(userId, roomId);
        dispatch(outcome);
        return outcome;
    }

    /** 邀请（受邀人在线收 ddz.invite 帧；离线走铃铛与 im 卡片） */
    public DdzInviteVO invite(Long userId, Long roomId, Long inviteeId)
    {
        DdzInviteVO invite = roomService.invite(userId, roomId, inviteeId);
        if (invite != null)
        {
            pushService.pushInviteReceived(inviteeId, invite);
        }
        return invite;
    }

    /** 对局动作（WS 主通道 / REST 备用共用；返回发起者视角快照） */
    public DdzStateVO act(Long userId, Long roomId, DdzActionRequest request)
    {
        DdzActionOutcome outcome = roomService.action(userId, roomId, request);
        dispatch(outcome);
        return outcome.getStates().get(userId);
    }

    /** 认输（立即结算；全员收快照 + ddz.over） */
    public DdzActionOutcome resign(Long userId, Long roomId)
    {
        DdzActionOutcome outcome = roomService.resign(userId, roomId);
        dispatch(outcome);
        return outcome;
    }

    /** 再来一局（全员确认后自动建新房同座次，直接发牌进叫分） */
    public DdzRematchVO rematch(Long userId, Long roomId)
    {
        DdzRematchVO rematch = roomService.rematch(userId, roomId);
        List<Long> members = roomService.roomMembers(roomId).stream()
                .map(seat -> seat.getUserId()).filter(id -> id != null).toList();
        pushService.pushRematch(members, rematch, rematch.getNewRoomId() != null);
        if (rematch.getNewRoomId() != null)
        {
            GameDdzRoom newRoom = roomService.findRoom(rematch.getNewRoomId());
            Map<Long, DdzStateVO> states = roomService.statesForRoom(rematch.getNewRoomId());
            pushService.pushStates(states);
            if (newRoom != null && newRoom.getDeadline() != null)
            {
                scheduleTimeout(newRoom.getId(), newRoom.getDeadline());
            }
        }
        return rematch;
    }

    /** 对局内聊天（推全员 room.message；发送者也收，前端按 id 去重） */
    public DdzRoomMessageVO sendRoomMessage(Long userId, Long roomId, String content)
    {
        DdzRoomMessageVO message = roomService.sendRoomMessage(userId, roomId, content);
        List<Long> members = roomService.roomMembers(roomId).stream()
                .map(seat -> seat.getUserId()).filter(id -> id != null).toList();
        pushService.pushRoomMessage(members, message);
        return message;
    }

    // ==================== 分发与超时调度 ====================

    /** 动作结果统一分发：快照推送 → 结算推送 → 超时定时器重挂/清理 → 房间事件 */
    private void dispatch(DdzActionOutcome outcome)
    {
        if (outcome == null)
        {
            return;
        }
        pushService.pushStates(outcome.getStates());
        if (outcome.getOver() != null)
        {
            pushService.pushOver(outcome.getMemberUserIds(), outcome.getOver());
        }
        if (outcome.getDeadline() != null)
        {
            scheduleTimeout(outcome.getRoomId(), outcome.getDeadline());
        }
        else
        {
            cancelTimeout(outcome.getRoomId());
        }
        // 房间级事件（入座/离座/开局/取消/流局）：全员 room.updated（大厅/房间页据此刷新与提示）
        String action = outcome.getEventAction();
        if (action != null && !action.isBlank() && !"created".equals(action) && !"settled".equals(action)
                && !"redealt".equals(action))
        {
            GameRoomEventVO event = buildEvent(outcome, action, outcome.getActorUserId());
            for (Long member : outcome.getMemberUserIds())
            {
                if (!java.util.Objects.equals(member, outcome.getActorUserId()))
                {
                    event.setTargetUserId(member);
                    pushService.pushInviteHandled(member, event);
                }
            }
        }
    }

    private GameRoomEventVO buildEvent(DdzActionOutcome outcome, String action, Long actorId)
    {
        GameRoomEventVO event = new GameRoomEventVO();
        event.setRoomId(outcome.getRoomId());
        event.setRoomNo(outcome.getRoomNo());
        event.setGameType(DdzRoomService.TYPE_CODE);
        event.setAction(action);
        event.setActorId(actorId);
        event.setOccurredAt(LocalDateTime.now());
        return event;
    }

    /** 重挂超时任务（先取消旧任务；已过期的 delay=0 立即触发） */
    public void scheduleTimeout(Long roomId, LocalDateTime deadline)
    {
        if (!timersEnabled) return;
        cancelTimeout(roomId);
        long delay = Duration.between(LocalDateTime.now(), deadline).toMillis() + TIMEOUT_GRACE_MS;
        timeoutTasks.put(roomId, timeoutScheduler.schedule(() -> onTimeout(roomId),
                Math.max(0, delay), TimeUnit.MILLISECONDS));
    }

    public void cancelTimeout(Long roomId)
    {
        ScheduledFuture<?> task = timeoutTasks.remove(roomId);
        if (task != null)
        {
            task.cancel(false);
        }
    }

    /** 超时触发：执行自动动作并分发；未执行（竞态/已终局）则按房间现状重挂或清理 */
    private void onTimeout(Long roomId)
    {
        timeoutTasks.remove(roomId);
        try
        {
            DdzActionOutcome outcome = roomService.autoAct(roomId);
            if (outcome != null)
            {
                dispatch(outcome);
                return;
            }
        }
        catch (Exception exception)
        {
            log.error("斗地主超时自动动作失败：roomId={}", roomId, exception);
        }
        GameDdzRoom room = roomService.findRoom(roomId);
        if (room != null && DdzRoomStatus.isRunning(room.getStatus()) && room.getDeadline() != null)
        {
            scheduleTimeout(roomId, room.getDeadline());
        }
        else
        {
            cancelTimeout(roomId);
        }
    }

    /** 启动恢复：扫描进行中房间重挂定时器（deadline 已过期的立即补执行自动动作） */
    @EventListener(BackendActivated.class)
    public void recoverRooms()
    {
        timersEnabled = true;
        try
        {
            List<GameDdzRoom> running = roomService.findRunningRooms();
            for (GameDdzRoom room : running)
            {
                if (room.getDeadline() != null)
                {
                    scheduleTimeout(room.getId(), room.getDeadline());
                }
                else
                {
                    log.warn("斗地主房间缺少 deadline，跳过超时恢复：roomId={}，status={}",
                            room.getId(), room.getStatus());
                }
            }
            if (!running.isEmpty())
            {
                log.info("斗地主超时恢复完成：{} 个进行中房间已重挂定时器", running.size());
            }
        }
        catch (Exception exception)
        {
            log.error("斗地主启动恢复扫描失败（不影响服务启动）", exception);
        }
    }

    @PreDestroy
    public void shutdown()
    {
        timeoutScheduler.shutdownNow();
    }
}
