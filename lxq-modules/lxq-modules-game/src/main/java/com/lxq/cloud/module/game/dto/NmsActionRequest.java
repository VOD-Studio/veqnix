package com.lxq.cloud.module.game.dto;

import lombok.Data;

import java.util.List;

/**
 * 牛马杀动作请求（出牌阶段主动作：play_card/end/buy_draw/sell_equip/use_skill/trade/borrow）。
 *
 * @author lxq
 */
@Data
public class NmsActionRequest
{
    /** 动作类型 */
    private String action;

    /** 所选手牌 uid（恒 1 张；空降高管/弃牌类为 2 张） */
    private List<Long> cardUids;

    /** 目标座位 */
    private Integer targetSeat;

    /** 第二目标（借刀杀人指向对象） */
    private Integer targetSeatB;

    /** 技能编码（use_skill） */
    private String skillCode;

    /** 装备槽（sell_equip/抢功甩锅指定槽位：WEAPON/ARMOR/HORSE_DEF/HORSE_ATK/JUDGE） */
    private String slot;

    /** 金额（trade/borrow） */
    private Integer money;
}
