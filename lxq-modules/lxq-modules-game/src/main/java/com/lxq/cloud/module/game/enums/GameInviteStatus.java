package com.lxq.cloud.module.game.enums;

/**
 * 对战邀请状态。
 *
 * <p>PENDING → ACCEPTED（接受即自动开局）/ REJECTED（房间回 WAITING 可再邀）；
 * 过期惰性判定（查询时顺手置 EXPIRED）；房主取消房间时关联邀请置 CANCELED。
 *
 * @author lxq
 */
public enum GameInviteStatus
{
    PENDING,

    ACCEPTED,

    REJECTED,

    EXPIRED,

    CANCELED
}
