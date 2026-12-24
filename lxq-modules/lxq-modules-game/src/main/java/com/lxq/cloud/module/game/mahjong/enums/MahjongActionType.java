package com.lxq.cloud.module.game.mahjong.enums;

/**
 * 玩家动作类型（WS mahjong_action / REST 备用通道共用）。摸牌由引擎在回合开始自动完成，不是独立动作。
 *
 * @author lxq
 */
public enum MahjongActionType
{
    /** 出牌（DRAWN 期，当前座位） */
    DISCARD,

    /** 自摸胡或响应弃牌胡 */
    HU,

    /** 杠：DRAWN 期=暗杠/补杠（gangKind 指定或自动推断）；CLAIM 期=明杠 */
    GANG,

    /** 碰（CLAIM 期） */
    PENG,

    /** 吃上家出牌，tile 指定顺子的第一张 */
    CHI,

    /** 过：CLAIM 期放弃响应 */
    PASS
}
