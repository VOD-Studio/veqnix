package com.lxq.cloud.module.game.mahjong.engine;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 座位状态（手牌仅本人视角经 ViewBuilder 下发；其余座位只发张数）。
 *
 * @author lxq
 */
@Data
public class MahjongPlayerState implements Serializable
{
    private static final long serialVersionUID = 1L;

    private int seatNo;

    private long userId;

    private boolean bot;

    private String nickName;

    /** 暗手牌（有序；开局 13 张，摸牌/补牌后 14-3×面子数） */
    private List<String> hand = new ArrayList<>();

    private List<MahjongMeld> melds = new ArrayList<>();

    /** 弃牌河 */
    private List<MahjongDiscard> discards = new ArrayList<>();

    /** 结局分值（正=赢、负=输；结算写入） */
    private int score;

    /** 结局总番（胡者） */
    private int fanTotal;

    private boolean winner;
}
