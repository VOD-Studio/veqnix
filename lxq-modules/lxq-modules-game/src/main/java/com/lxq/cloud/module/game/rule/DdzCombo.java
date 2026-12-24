package com.lxq.cloud.module.game.rule;

import java.util.List;

/**
 * 斗地主一手牌的解析结果（不可变）。
 *
 * @param type      牌型
 * @param mainRank  主 rank（比较基准：顺子/连对/飞机取机身最高点；王炸取大王 rank）
 * @param bodyCount 机身长度（顺子/连对/飞机=点数个数；其余=1）——同型同长才可互压
 * @param cards     原始牌（保持调用方输入顺序）
 * @author lxq
 */
public record DdzCombo(DdzCardType type, int mainRank, int bodyCount, List<Integer> cards)
{
}
