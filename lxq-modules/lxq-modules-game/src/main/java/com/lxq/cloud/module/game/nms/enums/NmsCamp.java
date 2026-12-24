package com.lxq.cloud.module.game.nms.enums;

/**
 * 牛马杀阵营（胜负结算口径）。
 *
 * @author lxq
 */
public enum NmsCamp
{
    /** 公司方：老板 + 忠实员工 */
    BOSS_SIDE("公司方"),

    /** 反抗方：牛马员工 */
    REBEL_SIDE("牛马方"),

    /** 内鬼方：商业间谍（须残局 1v1 击杀老板才独胜） */
    SPY_SIDE("间谍方");

    private final String label;

    NmsCamp(String label)
    {
        this.label = label;
    }

    public String getLabel()
    {
        return label;
    }
}
