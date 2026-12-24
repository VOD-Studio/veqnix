package com.lxq.cloud.module.game.mahjong.enums;

/**
 * 副露类型。
 *
 * @author lxq
 */
public enum MahjongMeldKind
{
    CHI("吃", 3, false),

    /** 碰（3 张，fromSeat=出牌者） */
    PENG("碰", 3, false),

    /** 明杠（CLAIM 期对他人出牌杠，fromSeat=出牌者，杠后尾部补牌） */
    MING_GANG("明杠", 4, true),

    /** 暗杠（DRAWN 期 4 张在手，杠后尾部补牌） */
    AN_GANG("暗杠", 4, true),

    /** 补杠（DRAWN 期对已有碰加第 4 张，杠后尾部补牌） */
    BU_GANG("补杠", 4, true);

    private final String label;

    private final int count;

    private final boolean kong;

    MahjongMeldKind(String label, int count, boolean kong)
    {
        this.label = label;
        this.count = count;
        this.kong = kong;
    }

    public String getLabel()
    {
        return label;
    }

    public int getCount()
    {
        return count;
    }

    public boolean isKong()
    {
        return kong;
    }
}
