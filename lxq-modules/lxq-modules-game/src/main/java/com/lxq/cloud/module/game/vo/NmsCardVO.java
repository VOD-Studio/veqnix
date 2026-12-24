package com.lxq.cloud.module.game.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 牛马杀卡牌视图（手牌/判定区/装备通用；名称与描述随卡牌注册表下发，前端零硬编码）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NmsCardVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 局内唯一 ID */
    private Long uid;

    /** 定义编码 */
    private String code;

    /** 名称 */
    private String name;

    /** 花色（SPADE/HEART/CLUB/DIAMOND） */
    private String suit;

    /** 点数 1~13 */
    private Integer rank;

    /** 大类（BASIC/INSTANT/DELAY/EQUIPMENT） */
    private String type;

    /** 装备槽（仅装备牌） */
    private String slot;

    /** 武器攻击范围 */
    private Integer range;

    /** 规则描述 */
    private String description;
}
