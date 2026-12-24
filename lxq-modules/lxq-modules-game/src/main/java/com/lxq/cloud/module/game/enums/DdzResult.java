package com.lxq.cloud.module.game.enums;

/**
 * 斗地主对局结果（按阵营判定胜负：任一方先出完手牌即其阵营获胜；认输同口径）。
 *
 * @author lxq
 */
public enum DdzResult
{
    /** 地主获胜（地主先出完 / 农民认输） */
    LANDLORD_WIN("地主获胜"),

    /** 农民获胜（任一农民先出完 / 地主认输） */
    FARMER_WIN("农民获胜");

    private final String label;

    DdzResult(String label)
    {
        this.label = label;
    }

    public String label()
    {
        return label;
    }
}
