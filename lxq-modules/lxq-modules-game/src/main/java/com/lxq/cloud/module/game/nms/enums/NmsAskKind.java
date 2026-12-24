package com.lxq.cloud.module.game.nms.enums;

/**
 * 牛马杀交互询问类型（单活跃询问 NmsAsk 与多人收集 NmsCollect 共用）。
 *
 * @author lxq
 */
public enum NmsAskKind
{
    /** 出牌阶段操作（play_card/end/buy_draw/sell_equip/use_skill/trade/borrow） */
    PLAY,

    /** 弃牌选择 */
    DISCARD,

    /** 是否打出【无所d谓】 */
    DODGE,

    /** 是否打出【请假】救援 */
    RESCUE,

    /** 是否弃牌发动【摸鱼护盾】免伤 */
    SHIELD,

    /** 受伤后是否发动【甩锅高手】反击 */
    RETALIATE,

    /** 是否打出【已读不回】反制锦囊 */
    COUNTER,

    /** 是否追加【上强度】（OKR 联动） */
    OKR_CHAIN,

    /** 出来单挑：是否打出【无所d谓】 */
    DUEL,

    /** 会议对齐：选 1 张手牌拼点 */
    ALIGN_PICK,

    /** 借刀杀人：出强 or 交械 */
    BORROW_BLADE,

    /** 交易应答（接受/拒绝） */
    TRADE_ANSWER,

    /** 借款应答（借/不借） */
    BORROW_ANSWER,

    /** 是否弃牌发动【铁腕管理】令被抵消的攻击生效（老板技能） */
    PIERCE,

    /** 老板平票裁决（指定绩效胜者） */
    BOSS_TIE,

    /** 老板追加罚款（指定 1 人罚 1000） */
    BOSS_FINE,

    /** ---- 收集制（NmsCollect，多座次并行提交、统一截止） ---- */

    /** 绩效暗投：全员背投一名玩家 */
    VOTE,

    /** 常驻卡 2 选 1 */
    SKILL_PICK
}
