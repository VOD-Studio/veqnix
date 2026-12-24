package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 座位视图（手牌 hand 仅本人视角/终局全员亮牌/后台审计填充；进行中他人只给 handCount）。
 *
 * @author lxq
 */
@Data
public class MahjongSeatVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private Integer seatNo;

    private Long userId;

    private String userName;

    private String nickName;

    private String avatar;

    private Boolean isBot;

    /** 等待期准备标记（仅展示，满员即可开始） */
    private Integer ready;

    /** 结局分值 */
    private Integer score;

    private Integer fanTotal;

    private Integer isWinner;

    /** 是否庄家（0 号位首摸） */
    private Boolean isDealer;

    private Integer rematch;

    private Integer handCount;

    private List<String> hand;

    private List<MahjongMeldVO> melds = new ArrayList<>();

    private List<MahjongDiscardVO> discards = new ArrayList<>();
}
