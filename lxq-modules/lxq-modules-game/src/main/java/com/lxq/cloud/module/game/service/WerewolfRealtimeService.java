package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.dto.WerewolfActionRequest;
import com.lxq.cloud.module.game.dto.WerewolfCreateRoomRequest;
import com.lxq.cloud.module.game.entity.GameWerewolfRoom;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfEngine;
import com.lxq.cloud.module.game.werewolf.engine.WerewolfGameState;
import com.lxq.cloud.module.game.vo.WerewolfInviteVO;
import com.lxq.cloud.module.game.vo.WerewolfRematchVO;
import com.lxq.cloud.module.game.vo.WerewolfRoomMessageVO;
import com.lxq.cloud.module.game.vo.WerewolfStateVO;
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
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 狼人杀实时协调器（REST/WS/超时定时器/机器人定时器 四入口共用的"事务提交后"分发：
 * 按人脱敏快照推送 + 终局推送 + 超时/机器人定时器重挂清理 + 房间事件）。
 *
 * <p>超时机制与斗地主/牛马杀同款：deadline 落库（game_werewolf_room.deadline），内存定时器触发
 * roomService.autoAct（与用户动作竞争同一把条带锁与同一条条件 UPDATE）；服务重启经
 * BackendActivated 扫描 PLAYING 房间重挂——已过期的立即补执行。待动作者含机器人时另挂
 * 短延迟机器人定时器（400~1200ms 拟人延迟），先于 deadline 触发。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WerewolfRealtimeService
{
    // 切流到接管之间的新动作已落库，接管时按最新状态统一恢复。
    private volatile boolean timersEnabled;

    /** 超时任务的额外宽限（毫秒）：让"恰好压线"的用户动作先落库 */
    private static final long TIMEOUT_GRACE_MS = 500;

    /** 连续失败流局阈值（引擎异常为确定性失败，重试只会无限刷日志） */
    private static final int MAX_TIMER_FAILURES = 8;

    private final WerewolfRoomService roomService;

    private final WerewolfPushService pushService;

    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "werewolf-timer");
        thread.setDaemon(true);
        return thread;
    });

    /** roomId → 挂起的定时器任务（动作推进时重挂，终局时清理） */
    private final Map<Long, ScheduledFuture<?>> timerTasks = new ConcurrentHashMap<>();

    /** roomId → 定时器连续失败次数 */
    private final Map<Long, Integer> failureStreaks = new ConcurrentHashMap<>();

    // ==================== REST/WS 入口编排 ====================

    public WerewolfRoomService.WerewolfOutcome createRoom(Long userId, WerewolfCreateRoomRequest request)
    {
        return dispatch(roomService.createRoom(userId, request));
    }

    public WerewolfRoomService.WerewolfOutcome joinByNo(Long userId, String roomNo)
    {
        return dispatch(roomService.joinByNo(userId, roomNo));
    }

    public WerewolfRoomService.WerewolfOutcome joinRoom(Long userId, Long roomId)
    {
        return joinRoom(userId, roomId, false);
    }

    public WerewolfRoomService.WerewolfOutcome joinRoom(Long userId, Long roomId, boolean viaLink)
    {
        return dispatch(roomService.joinRoom(userId, roomId, viaLink));
    }

    public void convertToBotOpenRoom(Long roomId) { roomService.convertToBotOpenRoom(roomId); }

    public WerewolfRoomService.WerewolfOutcome ready(Long userId, Long roomId, boolean ready)
    {
        return dispatch(roomService.ready(userId, roomId, ready));
    }

    public WerewolfRoomService.WerewolfOutcome addBot(Long userId, Long roomId)
    {
        return dispatch(roomService.addBot(userId, roomId));
    }

    public WerewolfRoomService.WerewolfOutcome removeBot(Long userId, Long roomId, Integer seatNo)
    {
        return dispatch(roomService.removeBot(userId, roomId, seatNo));
    }

    public WerewolfRoomService.WerewolfOutcome startGame(Long userId, Long roomId)
    {
        return dispatch(roomService.startGame(userId, roomId));
    }

    public WerewolfRoomService.WerewolfOutcome leaveRoom(Long userId, Long roomId)
    {
        return dispatch(roomService.leaveRoom(userId, roomId));
    }

    public WerewolfRoomService.WerewolfOutcome cancelRoom(Long userId, Long roomId)
    {
        return dispatch(roomService.cancelRoom(userId, roomId));
    }

    public WerewolfInvitePayload invite(Long userId, Long roomId, Long inviteeId)
    {
        WerewolfInviteVO invite = roomService.invite(userId, roomId, inviteeId);
        if (invite != null)
        {
            pushService.pushInviteReceived(inviteeId, invite);
        }
        return new WerewolfInvitePayload(invite, roomId);
    }

    public record WerewolfInvitePayload(WerewolfInviteVO invite, Long roomId)
    {
    }

    public WerewolfRoomService.WerewolfOutcome acceptInvite(Long userId, Long inviteId)
    {
        return dispatch(roomService.acceptInvite(userId, inviteId));
    }

    /** 玩家动作（WS 主通道 / REST 备用共用；返回发起者视角快照） */
    public WerewolfStateVO act(Long userId, Long roomId, WerewolfActionRequest request)
    {
        WerewolfRoomService.WerewolfOutcome outcome = roomService.act(userId, roomId, request);
        dispatch(outcome);
        return outcome.states.get(userId);
    }

    public WerewolfRematchVO rematch(Long userId, Long roomId)
    {
        WerewolfRematchVO rematch = roomService.rematch(userId, roomId);
        List<Long> members = roomService.listMemberUserIds(roomId);
        pushService.pushRematch(members, rematch, rematch.getNewRoomId() != null);
        if (rematch.getNewRoomId() != null)
        {
            dispatch(roomService.findOutcomeForPush(rematch.getNewRoomId()));
        }
        return rematch;
    }

    public WerewolfRoomMessageVO sendRoomMessage(Long userId, Long roomId, String content)
    {
        WerewolfRoomMessageVO message = roomService.sendRoomMessage(userId, roomId, content);
        List<Long> members = roomService.listMemberUserIds(roomId);
        pushService.pushRoomMessage(members, message);
        return message;
    }

    // ==================== 分发与调度 ====================

    /** 动作结果统一分发：快照推送 → 终局推送 → 定时器重挂/清理 → 房间事件 */
    public WerewolfRoomService.WerewolfOutcome dispatch(WerewolfRoomService.WerewolfOutcome outcome)
    {
        if (outcome == null)
        {
            return null;
        }
        pushService.pushStates(outcome.states);
        if (outcome.over != null)
        {
            pushService.pushOver(outcome.memberUserIds, outcome.over);
        }
        String action = outcome.eventAction;
        if (action != null && !action.isBlank() && !"started".equals(action))
        {
            GameWerewolfRoom room = roomService.findRoom(outcome.roomId);
            if (room != null && !GameWerewolfRoom.STATUS_PLAYING.equals(room.getStatus()))
            {
                for (Long member : outcome.memberUserIds)
                {
                    if (!member.equals(outcome.actorUserId))
                    {
                        pushService.pushRoomEvent(member, outcome.roomId, outcome.roomNo, action);
                    }
                }
            }
        }
        scheduleTimers(outcome);
        return outcome;
    }

    /** 按引擎态挂定时器：终局清理；待动作者含机器人挂短延迟机器人定时器；否则挂 deadline 超时 */
    private void scheduleTimers(WerewolfRoomService.WerewolfOutcome outcome)
    {
        if (!timersEnabled) return;
        Long roomId = outcome.roomId;
        WerewolfGameState state = outcome.state;
        cancelTimer(roomId);
        if (state == null || state.isFinished())
        {
            return;
        }
        List<Integer> pending = WerewolfEngine.pendingSeats(state);
        if (pending.isEmpty())
        {
            return;
        }
        long deadlineMs = state.getDeadline();
        long timeLeft = Math.max(0, deadlineMs - System.currentTimeMillis());
        boolean botPending = false;
        for (Integer seat : pending)
        {
            if (state.player(seat).isBot())
            {
                botPending = true;
                break;
            }
        }
        long delay;
        if (botPending)
        {
            // 机器人拟人延迟（400~1200ms），且不晚于 deadline
            delay = Math.min(400 + ThreadLocalRandom.current().nextInt(800), timeLeft);
        }
        else
        {
            delay = timeLeft + TIMEOUT_GRACE_MS;
        }
        timerTasks.put(roomId, scheduler.schedule(() -> onTimer(roomId),
                Math.max(0, delay), TimeUnit.MILLISECONDS));
    }

    public void cancelTimer(Long roomId)
    {
        ScheduledFuture<?> task = timerTasks.remove(roomId);
        if (task != null)
        {
            task.cancel(false);
        }
    }

    /** 定时器触发：机器人决策/超时默认动作并分发；竞态败者按现状重挂或清理（连续失败超限自动流局止血） */
    private void onTimer(Long roomId)
    {
        timerTasks.remove(roomId);
        try
        {
            WerewolfRoomService.WerewolfOutcome outcome = roomService.autoAct(roomId);
            if (outcome != null)
            {
                failureStreaks.remove(roomId);
                dispatch(outcome);
                return;
            }
        }
        catch (Exception exception)
        {
            log.error("狼人杀定时器自动动作失败：roomId={}", roomId, exception);
            int streak = failureStreaks.merge(roomId, 1, Integer::sum);
            if (streak >= MAX_TIMER_FAILURES)
            {
                log.error("狼人杀定时器连续 {} 次失败，房间自动流局：roomId={}", streak, roomId);
                failureStreaks.remove(roomId);
                try
                {
                    WerewolfRoomService.WerewolfOutcome outcome = roomService.abortStuck(roomId);
                    if (outcome != null)
                    {
                        dispatch(outcome);
                    }
                }
                catch (Exception fatal)
                {
                    log.error("狼人杀异常房间流局失败：roomId={}", roomId, fatal);
                    cancelTimer(roomId);
                }
                return;
            }
            timerTasks.put(roomId, scheduler.schedule(() -> onTimer(roomId), 1, TimeUnit.SECONDS));
            return;
        }
        failureStreaks.remove(roomId);
        GameWerewolfRoom room = roomService.findRoom(roomId);
        if (room != null && GameWerewolfRoom.STATUS_PLAYING.equals(room.getStatus()) && room.getDeadline() != null)
        {
            cancelTimer(roomId);
            long delay = Duration.between(LocalDateTime.now(), room.getDeadline()).toMillis() + TIMEOUT_GRACE_MS;
            timerTasks.put(roomId, scheduler.schedule(() -> onTimer(roomId),
                    Math.max(500, delay), TimeUnit.MILLISECONDS));
        }
        else
        {
            cancelTimer(roomId);
        }
    }

    /** 启动恢复：扫描进行中房间按快照重挂定时器（deadline 已过期的立即补执行） */
    @EventListener(BackendActivated.class)
    public void recoverRooms()
    {
        timersEnabled = true;
        try
        {
            List<GameWerewolfRoom> running = roomService.findRunningRooms();
            for (GameWerewolfRoom room : running)
            {
                if (room.getDeadline() != null)
                {
                    long delay = Duration.between(LocalDateTime.now(), room.getDeadline()).toMillis() + TIMEOUT_GRACE_MS;
                    timerTasks.put(room.getId(), scheduler.schedule(() -> onTimer(room.getId()),
                            Math.max(0, delay), TimeUnit.MILLISECONDS));
                }
                else
                {
                    log.warn("狼人杀进行中房间缺少 deadline，跳过超时恢复：roomId={}", room.getId());
                }
            }
            if (!running.isEmpty())
            {
                log.info("狼人杀启动恢复完成：{} 个进行中房间已重挂定时器", running.size());
            }
        }
        catch (Exception exception)
        {
            log.error("狼人杀启动恢复扫描失败（不影响服务启动）", exception);
        }
    }

    @PreDestroy
    public void shutdown()
    {
        scheduler.shutdownNow();
    }
}
