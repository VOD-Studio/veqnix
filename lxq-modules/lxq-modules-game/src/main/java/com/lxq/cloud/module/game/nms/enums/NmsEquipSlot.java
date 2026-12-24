package com.lxq.cloud.module.game.nms.enums;

/**
 * 牛马杀装备槽位（每槽一件，重复装备顶替旧件入弃牌堆）。
 *
 * @author lxq
 */
public enum NmsEquipSlot
{
    /** 武器（决定攻击范围与攻击联动效果） */
    WEAPON("武器"),

    /** 防具 */
    ARMOR("防具"),

    /** 防御坐骑（BBA：他人计算与你的距离 +1） */
    HORSE_DEF("防御坐骑"),

    /** 进攻坐骑（地铁：你计算与他人的距离 -1） */
    HORSE_ATK("进攻坐骑");

    private final String label;

    NmsEquipSlot(String label)
    {
        this.label = label;
    }

    public String getLabel()
    {
        return label;
    }
}
