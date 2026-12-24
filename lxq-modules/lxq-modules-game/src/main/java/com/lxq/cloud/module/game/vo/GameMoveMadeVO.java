package com.lxq.cloud.module.game.vo;

import lombok.Data;

/**
 * 落子成功下行帧出参（move.made）：发给对局双方（发送者也收，前端确认后才画子）。
 *
 * @author lxq
 */
@Data
public class GameMoveMadeVO
{
    private Long roomId;

    private String gameType;

    /** 双方玩家ID（多端同步与推送目标用） */
    private Long blackPlayerId;

    private Long whitePlayerId;

    private GameMoveVO move;

    /** 下一回合颜色（终局时为 null） */
    private Integer currentTurn;

    private Integer moveCount;
}
