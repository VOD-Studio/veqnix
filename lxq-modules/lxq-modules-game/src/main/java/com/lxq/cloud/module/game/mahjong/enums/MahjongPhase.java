package com.lxq.cloud.module.game.mahjong.enums;

/**
 * 麻将对局阶段。
 *
 * <p>DRAWN：当前座位已摸牌（或吃碰后待出），可 胡/杠(暗杠·补杠)/出牌；
 * CLAIM：有人出牌后可吃碰杠胡座位的应答窗口（全部表态或超时即结算）；
 * FINISHED：胡牌或牌墙摸完流局。
 *
 * @author lxq
 */
public enum MahjongPhase
{
    DRAWN,

    CLAIM,

    FINISHED
}
