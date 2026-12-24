package com.lxq.cloud.module.game.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 游戏快捷消息配置。不同游戏通过 gameType 隔离，共用一套后台管理能力。
 *
 * @author lxq
 */
@Data
@TableName("game_quick_message")
public class GameQuickMessage implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 游戏类型编码，目前支持 ddz、nms、mahjong */
    private String gameType;

    /** 一键发送的消息正文 */
    private String content;

    /** 展示顺序，小值优先 */
    private Integer sort;

    /** 是否启用（1 启用，0 停用） */
    private Integer enabled;

    private String createBy;

    private LocalDateTime createTime;

    private String updateBy;

    private LocalDateTime updateTime;
}
