package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 对手在线状态下行帧出参（opponent.presence：断线提醒与"申请判胜"按钮的依据展示）。
 *
 * @author lxq
 */
@Data
public class GamePresenceVO
{
    private Long roomId;

    /** 状态变化的用户ID */
    private Long userId;

    private boolean online;

    /** 离线发生时间（offline 时有值，供前端展示"已断线 x 秒"） */
    private LocalDateTime since;
}
