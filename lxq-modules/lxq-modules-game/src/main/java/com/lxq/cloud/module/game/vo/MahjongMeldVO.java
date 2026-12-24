package com.lxq.cloud.module.game.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 副露视图。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MahjongMeldVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** CHI/PENG/MING_GANG/AN_GANG/BU_GANG */
    private String kind;

    private String kindLabel;

    /** 吃牌为顺子的起牌 */
    private String tile;

    private Integer fromSeat;

    /** 张数（碰 3、杠 4） */
    private Integer count;
}
