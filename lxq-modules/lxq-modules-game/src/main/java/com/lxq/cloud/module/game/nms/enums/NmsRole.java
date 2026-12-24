package com.lxq.cloud.module.game.nms.enums;

/**
 * 牛马杀身份枚举（老板全程明牌，其余暗置出局翻牌）。
 *
 * @author lxq
 */
public enum NmsRole
{
    /** 老板（主）：6 体力，公账 5000，全程明牌 */
    BOSS("老板", NmsCamp.BOSS_SIDE, true),

    /** 忠实员工（忠）：4 体力，存款 3000，暗置 */
    LOYAL_STAFF("忠实员工", NmsCamp.BOSS_SIDE, false),

    /** 牛马员工（反）：4 体力，存款 3000，暗置 */
    SLAVE_WORKER("牛马员工", NmsCamp.REBEL_SIDE, false),

    /** 商业间谍（内）：4 体力，存款 3000，暗置；其他员工出局时暗得 500 元并摸 1 张牌 */
    SPY("商业间谍", NmsCamp.SPY_SIDE, false);

    private final String label;

    private final NmsCamp camp;

    /** 是否全程明牌（仅老板） */
    private final boolean open;

    NmsRole(String label, NmsCamp camp, boolean open)
    {
        this.label = label;
        this.camp = camp;
        this.open = open;
    }

    public String getLabel()
    {
        return label;
    }

    public NmsCamp getCamp()
    {
        return camp;
    }

    public boolean isOpen()
    {
        return open;
    }

    /** 是否员工（非老板） */
    public boolean isStaff()
    {
        return this != BOSS;
    }
}
