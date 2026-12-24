package com.lxq.cloud.module.game.vo;

import lombok.Data;

/**
 * 再来一局下行帧出参（rematch.offered / rematch.started）。
 *
 * <p>offered：一方确认后双方同步意愿看板；started：双方均已确认，
 * 服务端已创建新房（黑白互换），newRoomId 非空，前端跳转新房间。
 *
 * @author lxq
 */
@Data
public class GameRematchVO
{
    /** 原房间ID */
    private Long roomId;

    private String gameType;

    /** 双方玩家ID（推送目标用） */
    private Long blackPlayerId;

    private Long whitePlayerId;

    private Integer rematchBlack;

    private Integer rematchWhite;

    /** 新房间ID（仅 rematch.started 有值） */
    private Long newRoomId;
}
