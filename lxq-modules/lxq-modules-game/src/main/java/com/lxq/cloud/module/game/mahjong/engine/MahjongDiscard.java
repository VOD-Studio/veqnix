package com.lxq.cloud.module.game.mahjong.engine;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 弃牌河中的一张牌。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MahjongDiscard implements Serializable
{
    private static final long serialVersionUID = 1L;

    private String tile;

    /** 是否已被碰/明杠取走 */
    private boolean claimed;

    /** 是否摸即打（tsumogiri） */
    private boolean tsumogiri;
}
