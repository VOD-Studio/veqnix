package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 房间通用事件下行帧出参（room.updated：取消/过期等房间级变更，前端收到后刷新或退出）。
 *
 * @author lxq
 */
@Data
public class GameRoomEventVO
{
    private Long roomId;

    private String roomNo;

    private String gameType;

    /** 动作（canceled/expired/invite_accepted/invite_rejected） */
    private String action;

    /** 操作人用户ID */
    private Long actorId;

    /** 事件应送达的用户ID（如被邀请人；服务端填充） */
    private Long targetUserId;

    private LocalDateTime occurredAt;
}
