package com.lxq.cloud.module.game.rule;

/**
 * 斗地主牌型枚举（单副/两副通用；牌型判定见 DdzRuleEngine）。
 *
 * <p>两副牌（四人模式）特有：{@link #EIGHT_BOMB} 八张同点炸弹（压任意四张炸弹，同点比张数）、
 * {@link #ROCKET_SUPER} 四王超级王炸（一大一小各二，压一切含普通王炸）。
 *
 * @author lxq
 */
public enum DdzCardType
{
    /** 单张 */
    SINGLE("单张", false),

    /** 对子（含一对小王/一对大王） */
    PAIR("对子", false),

    /** 三张 */
    TRIO("三张", false),

    /** 三带一（翅膀可为任意单张，含王与同点第四张） */
    TRIO_ONE("三带一", false),

    /** 三带二 */
    TRIO_PAIR("三带二", false),

    /** 顺子（≥5 连，3~A，每点恰一张，不含 2 与王） */
    STRAIGHT("顺子", false),

    /** 连对（≥3 连对，3~A） */
    PAIR_STRAIGHT("连对", false),

    /** 飞机（≥2 组连续三张，3~A，不含 2 与王） */
    PLANE("飞机", false),

    /** 飞机带单翅（翅膀数=机身组数，翅膀任意） */
    PLANE_ONE("飞机带单翅", false),

    /** 飞机带对翅（翅膀对数=机身组数） */
    PLANE_PAIR("飞机带对翅", false),

    /** 四带二单（两张翅膀可同点） */
    FOUR_TWO_SINGLE("四带二单", false),

    /** 四带两对 */
    FOUR_TWO_PAIR("四带两对", false),

    /** 炸弹（四张同点） */
    BOMB("炸弹", true),

    /** 八张炸弹（两副牌同点八张，压任意四张炸弹） */
    EIGHT_BOMB("八张炸弹", true),

    /** 王炸（一小一大） */
    ROCKET("王炸", true),

    /** 超级王炸（两副牌四王） */
    ROCKET_SUPER("超级王炸", true);

    private final String label;

    private final boolean bombFamily;

    DdzCardType(String label, boolean bombFamily)
    {
        this.label = label;
        this.bombFamily = bombFamily;
    }

    public String label()
    {
        return label;
    }

    /** 是否炸弹族（炸弹/八张炸弹/王炸——出牌时倍数翻倍、可压任意普通牌型） */
    public boolean isBombFamily()
    {
        return bombFamily;
    }
}
