package com.lxq.cloud.module.game.nms.enums;

/**
 * 牛马杀卡牌花色（判定/装备效果依赖花色与点数）。
 *
 * @author lxq
 */
public enum NmsSuit
{
    SPADE("♠", false),
    HEART("♥", true),
    CLUB("♣", false),
    DIAMOND("♦", true);

    private final String symbol;

    private final boolean red;

    NmsSuit(String symbol, boolean red)
    {
        this.symbol = symbol;
        this.red = red;
    }

    public String getSymbol()
    {
        return symbol;
    }

    public boolean isRed()
    {
        return red;
    }
}
