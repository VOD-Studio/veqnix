package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 终局下行帧出参（game.over）。
 *
 * @author lxq
 */
@Data
public class GameOverVO
{
    private Long roomId;

    private String roomNo;

    private String gameType;

    /** 双方玩家ID（前端标识胜负归属、推送目标用） */
    private Long blackPlayerId;

    private Long whitePlayerId;

    /** GameResult.code（BLACK_WIN/…） */
    private String result;

    /** 结果中文标签（黑方获胜/白方认输/…） */
    private String resultLabel;

    private Long winnerId;

    private String winnerNickName;

    private Integer moveCount;

    /** 最终棋盘（0 空 1 黑 2 白，直接渲染） */
    private List<List<Integer>> finalBoard;

    private LocalDateTime endTime;
}
