package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 游戏战绩统计实体（27 号脚本；每用户每游戏一行，(user_id,game_type) 唯一，结算时 UPSERT 累计）。
 *
 * <p>斗地主结算与五子棋 finishRoom 双入口累计；门户大厅排行榜与后台战绩排行页共用。
 *
 * @author lxq
 */
@Data
@TableName("game_user_stat")
public class GameUserStat implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 游戏类型编码（gomoku/ddz；战绩与排行按类型隔离） */
    private String gameType;

    /** 总场次（已结算对局；平局只计场次不计胜负） */
    private Integer totalGames;

    /** 胜场数 */
    private Integer winGames;

    /** 负场数 */
    private Integer loseGames;

    /** 春天胜局数（本人获胜且对局带春天标记；斗地主专用） */
    private Integer springGames;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
