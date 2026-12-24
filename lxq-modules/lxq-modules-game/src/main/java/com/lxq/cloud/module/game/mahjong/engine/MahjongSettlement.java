package com.lxq.cloud.module.game.mahjong.engine;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 结算（Settlement）：番型拆解 + 四家分值变动（含可选杠分；总和恒为 0）。
 *
 * @author lxq
 */
@Data
public class MahjongSettlement implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** true=流局（牌墙摸完无人胡） */
    private boolean draw;

    /** 胡牌座位（流局=null） */
    private Integer winnerSeat;

    /** 点炮者座位，自摸或流局时为空 */
    private Integer discarderSeat;

    private List<MahjongFanItem> fans = new ArrayList<>();

    private int totalFan;

    /** 自摸时每家应付 = 底分 × 总番数 */
    private int perLoser;

    private int baseScore;

    /** 各座位分值变动（下标=座位） */
    private List<Integer> deltas = new ArrayList<>();

    private String endReason;

    private int wallLeft;

    public int delta(int seat)
    {
        return seat >= 0 && seat < deltas.size() ? deltas.get(seat) : 0;
    }
}
