package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 红中麻将动作审计日志（DRAW/HU/SETTLE 行含隐藏信息——门户时间线进行中脱敏，
 * 仅后台审计与终局可见；实时局面以 game_mahjong_room.state_json 为唯一事实来源）。
 *
 * @author lxq
 */
@Data
@TableName("game_mahjong_move")
public class GameMahjongMove
{
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 摸牌次数（动作发生时） */
    private Integer turnNo;

    /** 动作序号（房间内从 1 递增） */
    private Integer moveNo;

    /** 动作座位（系统动作 NULL） */
    private Integer seatNo;

    /** 动作用户 ID（系统动作 NULL） */
    private Long userId;

    /** 动作（START/DRAW/DISCARD/PENG/GANG/PASS/HU/DRAW_GAME/SETTLE） */
    private String action;

    /** 行为摘要 JSON */
    private String detailJson;

    /** 是否自动动作（1=超时系统代跑/机器人） */
    private Integer autoFlag;

    private LocalDateTime createTime;
}
