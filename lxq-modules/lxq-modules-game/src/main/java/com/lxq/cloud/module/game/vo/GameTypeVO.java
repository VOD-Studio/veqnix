package com.lxq.cloud.module.game.vo;

import lombok.Data;

/**
 * 游戏类型出参（门户游戏中心卡片）。
 *
 * @author lxq
 */
@Data
public class GameTypeVO
{
    private String typeCode;

    private String name;

    private String description;
}
