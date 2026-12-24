package com.lxq.cloud.module.game.nms.card;

import com.lxq.cloud.module.game.nms.enums.NmsSuit;

/**
 * 牛马杀卡牌实例（进入牌堆/手牌/装备区/判定区/弃牌堆的具体一张牌）。
 *
 * @param uid  局内唯一 ID（每局从 1 起编号；客户端引用只认 uid，服务器全量校验归属）
 * @param code 定义编码（NmsCardRegistry）
 * @param suit 花色（判定/装备效果依赖）
 * @param rank 点数 1~13（A=1 … K=13；拼点/背锅判定依赖）
 * @author lxq
 */
public record NmsCard(long uid, String code, NmsSuit suit, int rank)
{
}
