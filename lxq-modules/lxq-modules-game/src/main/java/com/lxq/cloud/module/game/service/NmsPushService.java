package com.lxq.cloud.module.game.service;

import com.lxq.cloud.module.game.vo.NmsInviteVO;
import com.lxq.cloud.module.game.vo.NmsOverVO;
import com.lxq.cloud.module.game.vo.NmsRematchVO;
import com.lxq.cloud.module.game.vo.NmsRoomMessageVO;
import com.lxq.cloud.module.game.vo.NmsStateVO;
import com.lxq.cloud.module.game.websocket.GameFrameTypes;
import com.lxq.cloud.module.game.websocket.GameSessionRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 牛马杀 WebSocket 推送服务（nms.state 按人脱敏快照为主：每次动作后按接收者构建个人视角，
 * 幂等可重放，断线方重连后经 REST 详情恢复）。单实例本地直推；推送失败只记日志——
 * DB 是事实来源。房间事件/聊天复用 game 模块既有帧类型（room.updated / room.message）。
 *
 * @author lxq
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NmsPushService
{
    private final GameSessionRegistry sessionRegistry;

    /** 全量快照推全员（每人收到自己的脱敏视角） */
    public void pushStates(Map<Long, NmsStateVO> states)
    {
        if (states == null)
        {
            return;
        }
        states.forEach((userId, state) -> sessionRegistry.sendToUser(userId, GameFrameTypes.NMS_STATE, state));
    }

    /** 终局明细推全员（结果弹窗；快照中的 over 字段兜底） */
    public void pushOver(List<Long> memberUserIds, NmsOverVO over)
    {
        if (over == null)
        {
            return;
        }
        for (Long userId : memberUserIds)
        {
            if (userId != null)
            {
                sessionRegistry.sendToUser(userId, GameFrameTypes.NMS_OVER, over);
            }
        }
    }

    /** 新邀请实时提醒（在线直推 nms.invite；离线兜底走 nms-invite 域铃铛） */
    public void pushInviteReceived(Long inviteeId, NmsInviteVO invite)
    {
        sessionRegistry.sendToUser(inviteeId, GameFrameTypes.NMS_INVITE, invite);
    }

    /** 房间事件（入座/离座/解散/流局/机器人增减：房间页与大厅刷新提示） */
    public void pushRoomEvent(Long targetUserId, Long roomId, String roomNo, String action)
    {
        sessionRegistry.sendToUser(targetUserId, GameFrameTypes.NMS_ROOM_EVENT,
                java.util.Map.of("roomId", roomId == null ? 0L : roomId,
                        "roomNo", roomNo == null ? "" : roomNo,
                        "action", action == null ? "" : action,
                        "occurredAt", java.time.LocalDateTime.now().toString()));
    }

    /** 再来一局：offered=意愿看板；started=已建新房，前端跳转 */
    public void pushRematch(List<Long> targets, NmsRematchVO rematch, boolean started)
    {
        String frame = started ? GameFrameTypes.NMS_REMATCH_STARTED : GameFrameTypes.NMS_REMATCH_OFFERED;
        for (Long userId : targets)
        {
            if (userId != null)
            {
                sessionRegistry.sendToUser(userId, frame, rematch);
            }
        }
    }

    /** 对局内聊天推全员（发送者也收，前端按消息 id 去重；复用 game room.message 帧） */
    public void pushRoomMessage(List<Long> memberUserIds, NmsRoomMessageVO message)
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
