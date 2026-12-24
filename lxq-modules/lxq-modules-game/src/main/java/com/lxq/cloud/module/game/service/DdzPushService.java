package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.vo.DdzInviteVO;
import com.lxq.cloud.module.game.vo.DdzOverVO;
import com.lxq.cloud.module.game.vo.DdzRematchVO;
import com.lxq.cloud.module.game.vo.DdzRoomMessageVO;
import com.lxq.cloud.module.game.vo.DdzStateVO;
import com.lxq.cloud.module.game.vo.GameRoomEventVO;
import com.lxq.cloud.module.game.websocket.GameFrameTypes;
import com.lxq.cloud.module.game.websocket.GameSessionRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 斗地主 WebSocket 推送服务（ddz.state 全量快照为主：每次动作后按人过滤手牌推全员，
 * 幂等可重放，断线方重连后经 REST 详情恢复）。单实例本地直推；推送失败只记日志——
 * DB 是事实来源。房间事件/聊天复用 game 模块既有帧类型（room.updated / room.message）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DdzPushService
{
    private final GameSessionRegistry sessionRegistry;

    /** 全量快照推全员（每人收到自己的视角：手牌/可出性按接收者过滤） */
    public void pushStates(Map<Long, DdzStateVO> states)
    {
        if (states == null)
        {
            return;
        }
        states.forEach((userId, state) -> sessionRegistry.sendToUser(userId, GameFrameTypes.DDZ_STATE, state));
    }

    /** 结算明细推全员（结果弹窗；快照中的 over 字段兜底） */
    public void pushOver(List<Long> memberUserIds, DdzOverVO over)
    {
        if (over == null)
        {
            return;
        }
        for (Long userId : memberUserIds)
        {
            if (userId != null)
            {
                sessionRegistry.sendToUser(userId, GameFrameTypes.DDZ_OVER, over);
            }
        }
    }

    /** 新邀请实时提醒（在线直推 ddz.invite；离线兜底走 ddz-invite 域铃铛） */
    public void pushInviteReceived(Long inviteeId, DdzInviteVO invite)
    {
        sessionRegistry.sendToUser(inviteeId, GameFrameTypes.DDZ_INVITE, invite);
    }

    /** 邀请处理结果回邀请人（房间页/大厅刷新提示） */
    public void pushInviteHandled(Long inviterId, GameRoomEventVO event)
    {
        sessionRegistry.sendToUser(inviterId, GameFrameTypes.DDZ_INVITE_HANDLED, event);
    }

    /** 再来一局：offered=意愿看板；started=已建新房，前端跳转 */
    public void pushRematch(List<Long> targets, DdzRematchVO rematch, boolean started)
    {
        String frame = started ? GameFrameTypes.DDZ_REMATCH_STARTED : GameFrameTypes.DDZ_REMATCH_OFFERED;
        for (Long userId : targets)
        {
            if (userId != null)
            {
                sessionRegistry.sendToUser(userId, frame, rematch);
            }
        }
    }

    /** 对局内聊天推全员（发送者也收，前端按消息 id 去重；复用 game room.message 帧） */
    public void pushRoomMessage(List<Long> memberUserIds, DdzRoomMessageVO message)
    {
        if (message == null)
        {
            return;
        }
        for (Long userId : memberUserIds)
        {
            if (userId != null)
            {
                sessionRegistry.sendToUser(userId, GameFrameTypes.ROOM_MESSAGE_EVENT, message);
            }
        }
    }

    /** 非法动作回发起者本人（复用 move.rejected，前端 game store 全局 toast） */
    public void pushActionRejected(Long userId, Long roomId, String message)
    {
        sessionRegistry.sendToUser(userId, GameFrameTypes.MOVE_REJECTED,
                Map.of("roomId", roomId == null ? 0L : roomId, "message", message,
                        "gameType", "ddz", "occurredAt", java.time.LocalDateTime.now().toString()));
    }
}
