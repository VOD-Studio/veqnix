package com.lxq.cloud.module.game.mahjong.enums;

/**
 * 红中麻将番型（番值唯一来源是 RuleConfig.fanTable，此处 defaultFan 仅作缺省值）。
 *
 * <p>计分口径（2026-12-16 定）：每家应付 = 底分 × 总番数，番型叠加——
 * 形状番（平胡/碰碰胡/七对）恰取其一，清一色叠加，杠上开花/海底捞月按情境叠加。
 *
 * @author lxq
 */
public enum MahjongFan
{
    /** 平胡：普通 4 面子 + 1 将 */
    PING_HU("平胡", 1),

    /** 碰碰胡：全刻子（含赖子补刻）+ 将 */
    PENG_PENG("碰碰胡", 2),

    /** 清一色：手牌与副露同为一种数牌花色（红中为赖子不破色，其余字牌破色） */
    QING_YI_SE("清一色", 4),

    /** 七对：7 对子（4 张相同算 2 对；不可有副露） */
    QI_DUI("七对", 4),

    /** 杠上开花：杠后补牌即胡 */
    GANG_SHANG_KAI("杠上开花", 2),

    /** 海底捞月：摸走牌墙最后一张即胡 */
    HAI_DI_LAO_YUE("海底捞月", 2);

    private final String label;

    private final int defaultFan;

    MahjongFan(String label, int defaultFan)
    {
        this.label = label;
        this.defaultFan = defaultFan;
    }

    public String getLabel()
    {
        return label;
    }

    public int getDefaultFan()
    {
        return defaultFan;
    }
}
