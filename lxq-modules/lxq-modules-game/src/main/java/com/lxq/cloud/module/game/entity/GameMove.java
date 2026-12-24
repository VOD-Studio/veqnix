package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 落子记录实体（每步一行；历史回放与棋盘重建的事实来源）。
 *
 * @author lxq
 */
@Data
@TableName("game_move")
public class GameMove implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roomId;

    /** 落子用户ID */
    private Long playerId;

    /** 棋子颜色（1 黑 2 白） */
    private Integer color;

    /** 横坐标（0~boardSize-1） */
    private Integer x;

    /** 纵坐标（0~boardSize-1） */
    private Integer y;

    /** 步数（从 1 递增，房间内唯一） */
    private Integer moveNo;

    private LocalDateTime createTime;
}
