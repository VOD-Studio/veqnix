package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 斗地主结算明细（ddz.over 帧；倍数拆解与全员亮牌）。
 *
 * @author lxq
 */
@Data
public class DdzOverVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    /** 结果（LANDLORD_WIN/FARMER_WIN） */
    private String result;

    private String resultLabel;

    /** 胜方阵营（1地主 2农民） */
    private Integer winnerSide;

    /** 最终倍数 = 叫分 × 2^炸弹数 ×（春天/反春天 2） */
    private Integer multiplier;

    private Integer bidScore;

    /** 炸弹/王炸出手次数 */
    private Integer bombTimes;

    /** 春天（地主胜且农民全未出牌）/ 反春天（农民胜且地主只出过一手） */
    private Boolean spring;

    private String springLabel;

    /** 终局亮牌：各座位（含剩余手牌 hand 与 scoreDelta） */
    private List<DdzSeatVO> seats;

    /** 底牌 */
    private List<Integer> bottomCards;

    /** 触发方式（FINISH=出完手牌 / RESIGN=认输 / AUTO=超时自动出完） */
    private String trigger;

    private String endTime;
}
