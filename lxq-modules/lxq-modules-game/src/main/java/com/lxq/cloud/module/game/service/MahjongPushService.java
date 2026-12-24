package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.vo.MahjongInviteVO;
import com.lxq.cloud.module.game.vo.MahjongOverVO;
import com.lxq.cloud.module.game.vo.MahjongRematchVO;
import com.lxq.cloud.module.game.vo.MahjongRoomMessageVO;
import com.lxq.cloud.module.game.vo.MahjongStateVO;
import com.lxq.cloud.module.game.websocket.GameFrameTypes;
import com.lxq.cloud.module.game.websocket.GameSessionRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 麻将 WebSocket 推送服务（mahjong.state 按人脱敏快照为主：每次动作后按接收者构建个人视角，
 * 幂等可重放，断线方重连后经 REST 详情恢复）。单实例本地直推；推送失败只记日志——
 * DB 是事实来源。房间事件/聊天复用 game 模块既有帧类型（room.message / move.rejected）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MahjongPushService
{
    private final GameSessionRegistry sessionRegistry;

    /** 全量快照推全员（每人收到自己的脱敏视角） */
    public void pushStates(Map<Long, MahjongStateVO> states)
    {
        if (states == null)
        {
            return;
        }
        states.forEach((userId, state) -> sessionRegistry.sendToUser(userId, GameFrameTypes.MAHJONG_STATE, state));
    }

    /** 终局明细推全员（结果弹窗；快照中的 over 字段兜底） */
    public void pushOver(List<Long> memberUserIds, MahjongOverVO over)
    {
        if (over == null)
        {
            return;
        }
        for (Long userId : memberUserIds)
        {
            if (userId != null)
            {
                sessionRegistry.sendToUser(userId, GameFrameTypes.MAHJONG_OVER, over);
            }
        }
    }

    /** 新邀请实时提醒（在线直推 mahjong.invite；离线兜底走 mahjong-invite 域铃铛） */
    public void pushInviteReceived(Long inviteeId, MahjongInviteVO invite)
    {
        sessionRegistry.sendToUser(inviteeId, GameFrameTypes.MAHJONG_INVITE, invite);
    }

    /** 房间事件（入座/离座/解散/流局/机器人增减/准备：房间页与大厅刷新提示） */
    public void pushRoomEvent(Long targetUserId, Long roomId, String roomNo, String action)
    {
        sessionRegistry.sendToUser(targetUserId, GameFrameTypes.MAHJONG_ROOM_EVENT,
                Map.of("roomId", roomId == null ? 0L : roomId,
                        "roomNo", roomNo == null ? "" : roomNo,
                        "action", action == null ? "" : action,
                        "occurredAt", java.time.LocalDateTime.now().toString()));
    }

    /** 再来一局：offered=意愿看板；started=已建新房，前端跳转 */
    public void pushRematch(List<Long> targets, MahjongRematchVO rematch, boolean started)
    {
        String frame = started ? GameFrameTypes.MAHJONG_REMATCH_STARTED : GameFrameTypes.MAHJONG_REMATCH_OFFERED;
        for (Long userId : targets)
        {
            if (userId != null)
            {
                sessionRegistry.sendToUser(userId, frame, rematch);
            }
        }
    }

    /** 对局内聊天推全员（发送者也收，前端按消息 id 去重；复用 game room.message 帧） */
    public void pushRoomMessage(List<Long> memberUserIds, MahjongRoomMessageVO message)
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
}
