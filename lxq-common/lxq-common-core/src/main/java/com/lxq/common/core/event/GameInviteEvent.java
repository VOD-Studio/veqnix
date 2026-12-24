package com.lxq.common.core.event;

/**
 * 游戏对战邀请事件（game 模块发布，im 模块消费：在邀请双方单聊会话落一条 msgType=7 的
 * 对局邀请卡片消息，并随处理结果更新卡片状态）。
 *
 * <p>与 {@link UserModifiedEvent} 同款跨模块事件模式：game 发布方不依赖 im，
 * im 侧 AFTER_COMMIT 监听（fallbackExecution=true，系统消息独立事务提交）。
 *
 * @param inviteId 邀请ID（卡片幂等键 clientMsgId=sys-game-invite-{inviteId}）
 * @param roomId 房间ID（卡片点击进入对局）
 * @param roomNo 房间号（卡片展示）
 * @param gameType 游戏类型编码（如 gomoku）
 * @param gameName 游戏名（如 五子棋，卡片展示）
 * @param inviterId 邀请人（卡片消息的发送者）
 * @param inviteeId 受邀人（卡片消息的接收者）
 * @param status PENDING=发出邀请（插卡片）；ACCEPTED/REJECTED/CANCELED/EXPIRED=更新卡片状态
 * @author lxq
 */
public record GameInviteEvent(Long inviteId, Long roomId, String roomNo, String gameType, String gameName,
        Long inviterId, Long inviteeId, String status)
{
    public static final String STATUS_PENDING = "PENDING";

    public static final String STATUS_ACCEPTED = "ACCEPTED";

    public static final String STATUS_REJECTED = "REJECTED";

    public static final String STATUS_CANCELED = "CANCELED";

    public static final String STATUS_EXPIRED = "EXPIRED";
}
