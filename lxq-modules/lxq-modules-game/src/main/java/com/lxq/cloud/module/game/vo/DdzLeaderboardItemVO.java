package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 战绩排行条目（门户大厅排行榜与后台战绩排行页共用）。
 *
 * @author lxq
 */
@Data
public class DdzLeaderboardItemVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 名次（1 起；按所选排序维度） */
    private Long rank;

    private Long userId;

    private String userName;

    private String nickName;

    private String avatar;

    private Integer totalGames;

    private Integer winGames;

    private Integer loseGames;

    /** 胜率（0~1 两位小数；未参赛为 null） */
    private Double winRate;

    private Integer springGames;

    /** 参与的游戏类型清单（逗号分隔，如 "ddz,gomoku"；后台跨游戏聚合视图用） */
    private String gameTypes;
}
