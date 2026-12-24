package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 游戏类型配置实体（首期仅 gomoku 一行；新增游戏 = 插一行 + 实现 GameRuleService）。
 *
 * @author lxq
 */
@Data
@TableName("game_type")
public class GameType implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 类型编码（如 gomoku），业务主键 */
    @TableId(type = IdType.INPUT)
    private String typeCode;

    /** 展示名（如 五子棋） */
    private String name;

    /** 玩法说明（门户游戏中心卡片展示） */
    private String description;

    /** 是否启用（1 启用 0 停用，停用后门户不可新建房间，历史可查） */
    private Integer enabled;

    /** 排序（游戏中心展示顺序，小在前） */
    private Integer sort;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
