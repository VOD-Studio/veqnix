package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.entity.GameNmsRoom;
import com.lxq.cloud.module.game.nms.engine.NmsGameState;
import com.lxq.cloud.module.game.vo.NmsOverVO;
import com.lxq.cloud.module.game.vo.NmsRematchVO;
import com.lxq.cloud.module.game.vo.NmsRoomMessageVO;
import com.lxq.cloud.module.game.vo.NmsStateVO;
import com.lxq.cloud.module.game.websocket.GameFrameTypes;
import com.lxq.cloud.module.game.websocket.GameSessionRegistry;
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
 * 牛马杀实时协调器（REST/WS/超时定时器/机器人定时器 四入口共用的"事务提交后"分发：
 * 按人脱敏快照推送 + 终局推送 + 超时/机器人定时器重挂清理 + 房间事件）。
 *
 * <p>超时机制与斗地主同款：deadline 落库（game_nms_room.deadline），内存定时器触发
 * roomService.autoAct（与用户动作竞争同一把条带锁与同一条条件 UPDATE）；服务重启经
 * BackendActivated 扫描 PLAYING 房间重挂——已过期的立即补执行。机器人待动作时另挂
 * 短延迟机器人定时器（400~1200ms 拟人延迟），先于 deadline 触发。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NmsRealtimeService
{
    // 切流到接管之间的新动作已落库，接管时按最新状态统一恢复。
    private volatile boolean timersEnabled;

    /** 超时任务的额外宽限（毫秒）：让"恰好压线"的用户动作先落库 */
    private static final long TIMEOUT_GRACE_MS = 500;

    private final NmsRoomService roomService;

    private final NmsPushService pushService;

    private final GameSessionRegistry sessionRegistry;

    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "nms-timer");
        thread.setDaemon(true);
        return thread;
    });

    /** roomId → 挂起的定时器任务（动作推进时重挂，终局时清理） */
    private final Map<Long, ScheduledFuture<?>> timerTasks = new ConcurrentHashMap<>();

    /** roomId → 定时器连续失败次数（引擎异常防无限重试：连续超限自动流局止血） */
    private final Map<Long, Integer> failureStreaks = new ConcurrentHashMap<>();

    /** 连续失败流局阈值 */
    private static final int MAX_TIMER_FAILURES = 8;

    // ==================== REST/WS 入口编排 ====================

    public NmsRoomService.NmsOutcome createRoom(Long userId, com.lxq.cloud.module.game.dto.NmsCreateRoomRequest request)
    {
        return dispatch(roomService.createRoom(userId, request));
    }

    public NmsRoomService.NmsOutcome addBot(Long userId, Long roomId, String botLevel)
    {
        return dispatch(roomService.addBot(userId, roomId, botLevel));
    }

    public NmsRoomService.NmsOutcome removeBot(Long userId, Long roomId, Integer seatNo)
    {
        return dispatch(roomService.removeBot(userId, roomId, seatNo));
    }

    public NmsRoomService.NmsOutcome startGame(Long userId, Long roomId)
    {
        return dispatch(roomService.startGame(userId, roomId));
    }

    /** 按房间号加入 */
    public NmsRoomService.NmsOutcome joinByNo(Long userId, String roomNo)
    {
        return dispatch(roomService.joinByNo(userId, roomNo));
    }

    public NmsRoomService.NmsOutcome joinRoom(Long userId, Long roomId)
    {
        return joinRoom(userId, roomId, false);
    }

    public NmsRoomService.NmsOutcome joinRoom(Long userId, Long roomId, boolean viaLink)
    {
        return dispatch(roomService.joinRoom(userId, roomId, viaLink));
    }

    public void convertToBotOpenRoom(Long roomId) { roomService.convertToBotOpenRoom(roomId); }

    public NmsRoomService.NmsOutcome leaveRoom(Long userId, Long roomId)
    {
        return dispatch(roomService.leaveRoom(userId, roomId));
    }

    public NmsRoomService.NmsOutcome cancelRoom(Long userId, Long roomId)
    {
        return dispatch(roomService.cancelRoom(userId, roomId));
    }

    public NmsInvitePayload invite(Long userId, Long roomId, Long inviteeId)
    {
        com.lxq.cloud.module.game.vo.NmsInviteVO invite = roomService.invite(userId, roomId, inviteeId);
        if (invite != null)
        {
            pushService.pushInviteReceived(inviteeId, invite);
        }
        return new NmsInvitePayload(invite, roomId);
    }

    public record NmsInvitePayload(com.lxq.cloud.module.game.vo.NmsInviteVO invite, Long roomId)
    {
    }

    public NmsRoomService.NmsOutcome acceptInvite(Long userId, Long inviteId)
    {
        return dispatch(roomService.acceptInvite(userId, inviteId));
    }

    /** 出牌动作（WS 主通道 / REST 备用共用；返回发起者视角快照） */
    public NmsStateVO act(Long userId, Long roomId, com.lxq.cloud.module.game.dto.NmsActionRequest request)
    {
        NmsRoomService.NmsOutcome outcome = roomService.act(userId, roomId, request);
        dispatch(outcome);
        return outcome.states.get(userId);
    }

    /** 应答动作 */
    public NmsStateVO reply(Long userId, Long roomId, com.lxq.cloud.module.game.dto.NmsReplyRequest request)
    {
        NmsRoomService.NmsOutcome outcome = roomService.reply(userId, roomId, request);
        dispatch(outcome);
        return outcome.states.get(userId);
    }

    public NmsRematchVO rematch(Long userId, Long roomId)
    {
        NmsRematchVO rematch = roomService.rematch(userId, roomId);
        List<Long> members = roomService.listMemberUserIds(roomId);
        pushService.pushRematch(members, rematch, rematch.getNewRoomId() != null);
        if (rematch.getNewRoomId() != null)
        {
            dispatch(roomService.findOutcomeForPush(rematch.getNewRoomId()));
        }
        return rematch;
    }

    public NmsRoomMessageVO sendRoomMessage(Long userId, Long roomId, String content)
    {
        NmsRoomMessageVO message = roomService.sendRoomMessage(userId, roomId, content);
        List<Long> members = roomService.listMemberUserIds(roomId);
        pushService.pushRoomMessage(members, message);
        return message;
    }

    // ==================== 分发与调度 ====================

    /** 动作结果统一分发：快照推送 → 终局推送 → 定时器重挂/清理 → 房间事件 */
    public NmsRoomService.NmsOutcome dispatch(NmsRoomService.NmsOutcome outcome)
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
        if (action != null && !action.isBlank() && !"created".equals(action) && !"started".equals(action)
                && !"settled".equals(action))
        {
            GameNmsRoom room = roomService.findRoom(outcome.roomId);
            if (room != null && !GameNmsRoom.STATUS_PLAYING.equals(room.getStatus()))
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

    /** 按引擎态挂定时器：终局清理；机器人待动作挂短延迟机器人定时器；否则挂 deadline 超时 */
    private void scheduleTimers(NmsRoomService.NmsOutcome outcome)
    {
        if (!timersEnabled) return;
        Long roomId = outcome.roomId;
        NmsGameState state = outcome.state;
        if (state == null || state.isFinished())
        {
            cancelTimer(roomId);
            return;
        }
        Integer pending = null;
        long deadlineMs = 0;
        if (state.getAsk() != null)
        {
            pending = state.getAsk().getSeat();
            deadlineMs = state.getAsk().getDeadline();
        }
        else if (state.getCollect() != null && state.getCollect().getPending() != null
                && !state.getCollect().getPending().isEmpty())
        {
            pending = state.getCollect().getPending().get(0);
            deadlineMs = state.getCollect().getDeadline();
        }
        if (pending == null)
        {
            cancelTimer(roomId);
            return;
        }
        var actor = state.getPlayers().get(pending);
        long timeLeft = Math.max(0, deadlineMs - System.currentTimeMillis());
        long delay;
        if (actor.isBot())
        {
            // 机器人拟人延迟（400~1200ms），且不晚于 deadline
            delay = Math.min(400 + ThreadLocalRandom.current().nextInt(800), timeLeft);
        }
        else
        {
            delay = timeLeft + TIMEOUT_GRACE_MS;
        }
        cancelTimer(roomId);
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
            NmsRoomService.NmsOutcome outcome = roomService.autoAct(roomId);
            if (outcome != null)
            {
                failureStreaks.remove(roomId);
                dispatch(outcome);
                return;
            }
        }
        catch (Exception exception)
        {
            log.error("牛马杀定时器自动动作失败：roomId={}", roomId, exception);
            int streak = failureStreaks.merge(roomId, 1, Integer::sum);
            if (streak >= MAX_TIMER_FAILURES)
            {
                // 引擎异常为确定性失败：重试只会在同一现场无限循环刷日志，流局止血
                log.error("牛马杀定时器连续 {} 次失败，房间自动流局：roomId={}", streak, roomId);
                failureStreaks.remove(roomId);
                try
                {
                    NmsRoomService.NmsOutcome outcome = roomService.abortStuck(roomId);
                    if (outcome != null)
                    {
                        dispatch(outcome);
                    }
                }
                catch (Exception fatal)
                {
                    log.error("牛马杀异常房间流局失败：roomId={}", roomId, fatal);
                    cancelTimer(roomId);
                }
                return;
            }
            timerTasks.put(roomId, scheduler.schedule(() -> onTimer(roomId), 1, TimeUnit.SECONDS));
            return;
        }
        failureStreaks.remove(roomId);
        GameNmsRoom room = roomService.findRoom(roomId);
        if (room != null && GameNmsRoom.STATUS_PLAYING.equals(room.getStatus()) && room.getDeadline() != null)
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

    /** 启动恢复：扫描进行中房间修复停滞现场并重挂定时器（deadline 已过期的立即补执行） */
    @EventListener(BackendActivated.class)
    public void recoverRooms()
    {
        timersEnabled = true;
        try
        {
            List<GameNmsRoom> running = roomService.findRunningRooms();
            int repaired = 0;
            for (GameNmsRoom room : running)
            {
                // 先走修复：队列空转的冻结房间（如历史 bug 遗留）由此续跑并重挂定时器；
                // 无停滞时等价于刷新快照 + 重挂，避免"deadline 为空"的冻结房间无人接管
                try
                {
                    NmsRoomService.NmsOutcome outcome = roomService.repairStalled(room.getId());
                    if (outcome != null)
                    {
                        dispatch(outcome);
                        repaired++;
                        continue;
                    }
                }
                catch (Exception exception)
                {
                    log.error("牛马杀启动修复失败：roomId={}", room.getId(), exception);
                }
                if (room.getDeadline() != null)
                {
                    long delay = Duration.between(LocalDateTime.now(), room.getDeadline()).toMillis()
                            + TIMEOUT_GRACE_MS;
                    timerTasks.put(room.getId(), scheduler.schedule(() -> onTimer(room.getId()),
                            Math.max(0, delay), TimeUnit.MILLISECONDS));
                }
                else
                {
                    log.warn("牛马杀房间缺少 deadline 且修复未接管，跳过超时恢复：roomId={}", room.getId());
                }
            }
            if (!running.isEmpty())
            {
                log.info("牛马杀启动恢复完成：{} 个进行中房间（{} 个经修复刷新）", running.size(), repaired);
            }
        }
        catch (Exception exception)
        {
            log.error("牛马杀启动恢复扫描失败（不影响服务启动）", exception);
        }
    }

    @PreDestroy
    public void shutdown()
    {
        scheduler.shutdownNow();
    }
}
