package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 开局下行帧出参（game.started）：双端共用的中性字段——myColor 不进帧，
 * 由前端按 black/whitePlayerId 自行判色。
 *
 * @author lxq
 */
@Data
public class GameStartedVO
{
    private Long roomId;

    private String roomNo;

    private String gameType;

    private Long ownerId;

    private Long blackPlayerId;

    private Long whitePlayerId;

    private Integer boardSize;

    /** 先手颜色（1 黑） */
    private Integer currentTurn;

    private LocalDateTime startTime;
}
