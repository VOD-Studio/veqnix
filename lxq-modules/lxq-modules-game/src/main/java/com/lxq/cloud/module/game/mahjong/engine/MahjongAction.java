package com.lxq.cloud.module.game.mahjong.engine;

import com.lxq.cloud.module.game.mahjong.enums.MahjongActionType;
import com.lxq.cloud.module.game.mahjong.enums.MahjongMeldKind;

/**
 * 玩家动作（客户端只发意图；合法性由引擎权威校验）。
 *
 * @param type 动作类型
 * @param tile 出牌/杠/碰的牌，吃牌时传顺子起牌
 * @param gangKind 杠类型（DRAWN 期可空=按手牌自动推断暗杠/补杠；CLAIM 期忽略=明杠）
 * @author lxq
 */
public record MahjongAction(MahjongActionType type, String tile, MahjongMeldKind gangKind)
{
    public static MahjongAction discard(String tile)
    {
        return new MahjongAction(MahjongActionType.DISCARD, tile, null);
    }

    public static MahjongAction hu()
    {
        return new MahjongAction(MahjongActionType.HU, null, null);
    }

    public static MahjongAction gang(String tile, MahjongMeldKind kind)
    {
        return new MahjongAction(MahjongActionType.GANG, tile, kind);
    }

    public static MahjongAction peng(String tile)
    {
        return new MahjongAction(MahjongActionType.PENG, tile, null);
    }

    public static MahjongAction pass()
    {
        return new MahjongAction(MahjongActionType.PASS, null, null);
    }
}
