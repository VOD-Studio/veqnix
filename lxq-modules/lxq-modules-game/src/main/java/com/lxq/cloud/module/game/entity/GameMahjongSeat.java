package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 红中麻将座位（房间成员/机器人标记/准备/结算冗余列；快照为实时事实来源，
 * 本表 score/fan_total/is_winner 在结算时固化供历史与后台查询）。
 *
 * @author lxq
 */
@Data
@TableName("game_mahjong_seat")
public class GameMahjongSeat
{
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 座位号（0=房主/庄家；出牌顺序 0→1→2→3 循环） */
    private Integer seatNo;

    /** 入座用户 ID（机器人为负数虚拟 ID） */
    private Long userId;

    /** 是否机器人 */
    private Integer isBot;

    /** 机器人难度（预留，本期仅简单机器人） */
    private String botLevel;

    /** 等待期准备标记（仅展示，满员即可开始） */
    private Integer ready;

    /** 结局分值（正赢负输；结算固化） */
    private Integer score;

    /** 结局总番（胡者；结算固化） */
    private Integer fanTotal;

    /** 是否胡牌（结算写入） */
    private Integer isWinner;

    /** 是否庄家（0 号位首摸） */
    private Integer isDealer;

    /** 再来一局意愿 */
    private Integer rematch;

    private LocalDateTime createTime;

    public static final int FLAG_NO = 0;

    public static final int FLAG_YES = 1;
}
