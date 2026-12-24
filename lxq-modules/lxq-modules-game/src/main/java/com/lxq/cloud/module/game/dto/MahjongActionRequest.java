package com.lxq.cloud.module.game.dto;

import com.lxq.cloud.module.game.mahjong.enums.MahjongMeldKind;
import lombok.Data;

/**
 * 麻将动作请求（REST 备用通道；WS mahjong_action 帧同构）。客户端只发意图，合法性由引擎权威校验。
 *
 * @author lxq
 */
@Data
public class MahjongActionRequest
{
    /** DISCARD/HU/GANG/PENG/CHI/PASS */
    private String action;

    /** 出牌/杠/碰的牌，CHI 时为顺子起牌 */
    private String tile;

    /** 杠类型（DRAWN 期可空=按手牌推断暗杠/补杠；CLAIM 期忽略=明杠） */
    private MahjongMeldKind gangKind;
}
