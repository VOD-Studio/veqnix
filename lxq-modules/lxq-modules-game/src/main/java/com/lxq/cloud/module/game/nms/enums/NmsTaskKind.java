package com.lxq.cloud.module.game.nms.enums;

/**
 * 牛马杀引擎工作队列任务类型（NmsTask.kind；引擎按 kind 分派执行）。
 * 交易/借款应答为行内挂出的 NmsAsk，不占任务类型。
 *
 * @author lxq
 */
public enum NmsTaskKind
{
    /** 开始玩家回合（PREPARE 起步） */
    START_TURN,

    /** 判定区翻牌（单张，index 指向判定区下标） */
    JUDGE_FLIP,

    /** 背锅等伤害链结束后恢复判定/回合（死者已由死亡链推进，直接忽略） */
    RESUME_TURN_PHASE,

    /** 摸牌阶段 */
    DRAW_PHASE,

    /** 出牌阶段：挂出 PLAY 询问 */
    PLAY_PHASE,

    /** 结束出牌阶段（主动结束/超时/带薪拉屎）：负债破产检查 + 转弃牌 */
    END_PLAY,

    /** 弃牌阶段：超上限挂 DISCARD 询问或直接过 */
    DISCARD_PHASE,

    /** 结束阶段：结束类技能触发 */
    END_PHASE,

    /** 推进回合指针（整圈则先入队整圈结算） */
    NEXT_TURN,

    /** 整圈结算：公司事件/生活成本/高级常驻卡/绩效 */
    ROUND_SETTLE,

    /** 绩效结算第一段（收集完成后统计票数、必要时挂老板裁决） */
    VOTE_RESOLVE,

    /** 绩效结算第二段（平票裁决完成后执行奖惩与老板追加罚款） */
    VOTE_RESOLVE2,

    /** 绩效全部结束 → 回到回合推进 */
    AFTER_VOTE,

    /** 攻击结算管线（免疫/离职证明/工位隔板/无所d谓询问） */
    RESOLVE_ATTACK,

    /** 防具【工位隔板】判定翻牌后继续攻击结算 */
    ARMOR_JUDGE,

    /** 询问【无所d谓】并挂出 */
    ASK_DODGE,

    /** 命中结算（武器命中联动 + 伤害入队） */
    HIT,

    /** 伤害管线（摸鱼护盾询问 → 实扣） */
    DAMAGE,

    /** 实扣体力（甩锅高手反击询问挂起） */
    APPLY_DAMAGE,

    /** 濒死：按行动顺位依次询问【请假】 */
    DYING,

    /** 死亡结算：翻身份/奖惩/离场/胜负检查 */
    DEATH,

    /** 及时锦囊【已读不回】反制窗口（通过后入队 EXEC_INSTANT） */
    COUNTER_WINDOW,

    /** 及时锦囊实际执行 */
    EXEC_INSTANT,

    /** AOE 逐目标结算（今晚加班） */
    AOE_STEP,

    /** 出来单挑轮转询问挂出 */
    DUEL_ASK,

    /** 会议对齐拼点询问挂出 */
    ALIGN_ASK,

    /** 会议对齐双方选牌完毕后的结算 */
    RESOLVE_ALIGN,

    /** 借刀杀人：武器持有者抉择询问挂出 */
    BORROW_BLADE_ASK,

    /** 终局（引擎置 finished，服务层固化结算） */
    GAME_OVER
}
