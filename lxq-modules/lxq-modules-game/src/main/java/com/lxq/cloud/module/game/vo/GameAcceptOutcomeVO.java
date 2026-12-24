package com.lxq.cloud.module.game.vo;

import lombok.Data;

/**
 * 接受邀请的结果（接受者 REST 响应 + 双方 game.started 推送）。
 *
 * @author lxq
 */
@Data
public class GameAcceptOutcomeVO
{
    /** 接受者视角的房间详情（含 myColor 与当前棋盘） */
    private GameRoomVO room;

    /** 开局帧体（推双方；中性字段，前端自行判色） */
    private GameStartedVO started;
}
