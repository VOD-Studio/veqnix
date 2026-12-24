package com.lxq.cloud.module.game.nms.enums;

/**
 * 牛马杀回合阶段（服务端权威推进，客户端只读）。
 *
 * @author lxq
 */
public enum NmsPhase
{
    /** 常驻技能选择（开局 2 选 1 / 第 4 轮高级卡 2 选 1，收集制） */
    PICK("选择常驻卡"),

    /** 准备阶段：触发常驻技能/跳过标记 */
    PREPARE("准备"),

    /** 判定阶段：判定区从顶到底翻牌（调休/驳回审批/背锅） */
    JUDGE("判定"),

    /** 摸牌阶段：摸 2 张 */
    DRAW("摸牌"),

    /** 出牌阶段 */
    PLAY("出牌"),

    /** 弃牌阶段：手牌超上限弃置 */
    DISCARD("弃牌"),

    /** 结束阶段 */
    END("结束"),

    /** 绩效暗投（第 3/6 轮整圈结算时） */
    VOTE("绩效投票"),

    /** 整圈结算（公司事件/生活成本/绩效/胜负检查） */
    SETTLE("轮次结算");

    private final String label;

    NmsPhase(String label)
    {
        this.label = label;
    }

    public String getLabel()
    {
        return label;
    }
}
