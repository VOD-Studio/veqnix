package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 我的战绩汇总（门户大厅"我的战绩"卡）。
 *
 * @author lxq
 */
@Data
public class DdzMyStatVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long userId;

    private String gameType;

    private Integer totalGames;

    private Integer winGames;

    private Integer loseGames;

    private Double winRate;

    private Integer springGames;

    /** 胜率榜名次（未达最低场次门槛为 null） */
    private Long winRateRank;
}
