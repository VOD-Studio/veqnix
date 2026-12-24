package com.lxq.cloud.module.game.mahjong.engine;

import com.lxq.cloud.module.game.mahjong.enums.MahjongMeldKind;
import lombok.Data;

import java.io.Serializable;

/**
 * 副露（吃/碰/明杠/暗杠/补杠）。
 *
 * @author lxq
 */
@Data
public class MahjongMeld implements Serializable
{
    private static final long serialVersionUID = 1L;

    private MahjongMeldKind kind;

    /** 副露牌，吃牌时存顺子起牌 */
    private String tile;

    /** 来源座位（碰/明杠=出牌者；暗杠/补杠=null） */
    private Integer fromSeat;

    public static MahjongMeld of(MahjongMeldKind kind, String tile, Integer fromSeat)
    {
        MahjongMeld meld = new MahjongMeld();
        meld.setKind(kind);
        meld.setTile(tile);
        meld.setFromSeat(fromSeat);
        return meld;
    }

    public boolean isKong()
    {
        return kind != null && kind.isKong();
    }
}
