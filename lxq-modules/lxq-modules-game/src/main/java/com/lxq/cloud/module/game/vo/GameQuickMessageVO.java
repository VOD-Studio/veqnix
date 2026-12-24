package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 游戏快捷消息展示对象。 */
@Data
public class GameQuickMessageVO
{
    private Long id;

    private String gameType;

    private String gameName;

    private String content;

    private Integer sort;

    private Integer enabled;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
