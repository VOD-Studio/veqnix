package com.lxq.cloud.module.game.werewolf.enums;

/**
 * 狼人杀阵营。
 *
 * @author lxq
 */
public enum WerewolfCamp
{
    /** 狼人阵营：存活狼人数 ≥ 存活好人数即获胜 */
    WOLF("狼人阵营"),

    /** 好人阵营：狼人全部出局即获胜 */
    GOOD("好人阵营");

    private final String displayName;

    WerewolfCamp(String displayName)
    {
        this.displayName = displayName;
    }

    public String getDisplayName()
    {
        return displayName;
    }
}
