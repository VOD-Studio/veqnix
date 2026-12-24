package com.lxq.cloud.module.game.nms.enums;

/**
 * 牛马杀卡牌大类。
 *
 * @author lxq
 */
public enum NmsCardType
{
    /** 基本牌（上强度/无所d谓/摸鱼/请假） */
    BASIC("基本牌"),

    /** 及时锦囊 */
    INSTANT("及时锦囊"),

    /** 延时锦囊（置于判定区） */
    DELAY("延时锦囊"),

    /** 装备牌 */
    EQUIPMENT("装备牌");

    private final String label;

    NmsCardType(String label)
    {
        this.label = label;
    }

    public String getLabel()
    {
        return label;
    }
}
