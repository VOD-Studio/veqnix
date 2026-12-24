package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.vo.GameInviteVO;
import com.lxq.cloud.module.game.vo.GameMoveOutcomeVO;
import com.lxq.cloud.module.game.vo.GameOverVO;
import com.lxq.cloud.module.game.vo.GamePresenceVO;
import com.lxq.cloud.module.game.vo.GameRematchVO;
import com.lxq.cloud.module.game.vo.GameRoomEventVO;
import com.lxq.cloud.module.game.vo.GameStartedVO;
import com.lxq.cloud.module.game.websocket.GameFrameTypes;
import com.lxq.cloud.module.game.websocket.GameSessionRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.WebSocketSession;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 游戏 WebSocket 推送服务（REST 与 WS 双入口共用；事务提交后由调用方触发）。
 *
 * <p>推送目标取自房间实体上的双方玩家 ID（事务内快照，符合"推送目标必须事务内快照"红线）。
 * 单实例本地直推；推送失败只记日志——DB 是事实来源，前端重连后经 REST 详情恢复。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GamePushService
{
    private final GameSessionRegistry sessionRegistry;

    /** 落子结果推双方+观战者：move.made（发送者也收，前端确认后画子）+ 终局时 game.over */
    public void pushMoveOutcome(Long blackPlayerId, Long whitePlayerId, GameMoveOutcomeVO outcome)
    {
        for (Long target : List.of(blackPlayerId, whitePlayerId))
        {
            if (target == null)
            {
                continue;
            }
            sessionRegistry.sendToUser(target, GameFrameTypes.MOVE_MADE, outcome.getMade());
            if (outcome.getOver() != null)
            {
                sessionRegistry.sendToUser(target, GameFrameTypes.GAME_OVER, outcome.getOver());
            }
        }
        // 观战者与对局双方收同一套棋局帧（无个人化字段）
        Long roomId = outcome.getMade() != null ? outcome.getMade().getRoomId()
                : (outcome.getOver() != null ? outcome.getOver().getRoomId() : null);
        if (roomId != null)
        {
            sessionRegistry.sendToWatchers(roomId, GameFrameTypes.MOVE_MADE, outcome.getMade());
            if (outcome.getOver() != null)
            {
                sessionRegistry.sendToWatchers(roomId, GameFrameTypes.GAME_OVER, outcome.getOver());
            }
        }
    }

    /** 开局推双方（接受邀请即自动开局） */
    public void pushGameStarted(Long blackPlayerId, Long whitePlayerId, GameStartedVO started)
    {
        for (Long target : List.of(blackPlayerId, whitePlayerId))
        {
            if (target == null)
            {
                continue;
            }
            sessionRegistry.sendToUser(target, GameFrameTypes.GAME_STARTED, started);
        }
    }

    /** 新邀请实时提醒（在线直推；离线兜底走站内通知铃铛） */
    public void pushInviteReceived(Long inviteeId, GameInviteVO invite)
    {
        sessionRegistry.sendToUser(inviteeId, GameFrameTypes.INVITE_RECEIVED, invite);
    }

    /** 邀请处理结果回邀请方 */
    public void pushInviteHandled(Long inviterId, String frameType, GameRoomEventVO event)
    {
        sessionRegistry.sendToUser(inviterId, frameType, event);
    }

    /** 房间级事件（取消/过期等）推相关人 */
    public void pushRoomEvent(Long targetUserId, GameRoomEventVO event)
    {
        sessionRegistry.sendToUser(targetUserId, GameFrameTypes.ROOM_UPDATED, event);
    }

    /** 对手在线状态变化（断线提醒/回线提示） */
    public void pushPresence(Long targetUserId, GamePresenceVO presence)
    {
        sessionRegistry.sendToUser(targetUserId, GameFrameTypes.OPPONENT_PRESENCE, presence);
    }

    /** 再来一局：offered=意愿更新看板；started=已建新房（黑白互换），前端跳转 */
    public void pushRematch(List<Long> targets, GameRematchVO rematch, boolean started)
    {
        String frame = started ? GameFrameTypes.REMATCH_STARTED : GameFrameTypes.REMATCH_OFFERED;
        for (Long target : targets)
        {
            if (target != null)
            {
                sessionRegistry.sendToUser(target, frame, rematch);
            }
        }
    }

    /** 非法落子回发起者本人（不影响对方；与 IM typing 静默策略不同——game 无 pending 消息误伤问题） */
    public void pushMoveRejected(Long userId, Long roomId, String message)
    {
        sessionRegistry.sendToUser(userId, GameFrameTypes.MOVE_REJECTED,
                java.util.Map.of("roomId", roomId, "message", message, "occurredAt",
                        LocalDateTime.now().toString()));
    }

    /** 对局内聊天消息推双方+观战者（发送者也收，前端按消息 id 去重） */
    public void pushRoomMessage(Long blackPlayerId, Long whitePlayerId,
            com.lxq.cloud.module.game.vo.GameRoomMessageVO message)
    {
        if (message == null)
        {
            return;
        }
        for (Long target : List.of(blackPlayerId, whitePlayerId))
        {
            if (target != null)
            {
                sessionRegistry.sendToUser(target, GameFrameTypes.ROOM_MESSAGE_EVENT, message);
            }
        }
        sessionRegistry.sendToWatchers(message.getRoomId(), GameFrameTypes.ROOM_MESSAGE_EVENT, message);
    }

    /** 观战订阅确认（含实时观战人数） */
    public void pushWatchAck(WebSocketSession session, Long roomId, int watcherCount)
    {
        sessionRegistry.sendToSession(session, GameFrameTypes.WATCH_ACK,
                java.util.Map.of("roomId", roomId, "watcherCount", watcherCount));
    }

    /** 观战人数变化广播：对局双方 + 房内观战者统一收 watch.ack（前端刷新人数与名单） */
    public void broadcastWatcherCount(Long blackPlayerId, Long whitePlayerId, Long roomId, int watcherCount)
    {
        java.util.Map<String, Object> payload = java.util.Map.of("roomId", roomId, "watcherCount", watcherCount);
        for (Long target : List.of(blackPlayerId, whitePlayerId))
        {
            if (target != null)
            {
                sessionRegistry.sendToUser(target, GameFrameTypes.WATCH_ACK, payload);
            }
        }
        sessionRegistry.sendToWatchers(roomId, GameFrameTypes.WATCH_ACK, payload);
    }
}
