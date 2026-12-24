package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 牛马杀终局明细（全员亮身份 + 阵营胜负 + 死亡顺位；nms.over 帧 / 快照 over 字段）。
 *
 * @author lxq
 */
@Data
public class NmsOverVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    /** BOSS_WIN/WORKER_WIN/SPY_WIN */
    private String result;

    private String resultLabel;

    /** BOSS_SIDE/REBEL_SIDE/SPY_SIDE */
    private String winnerCamp;

    private String endReason;

    private String endTime;

    /** 胜方座位 */
    private List<Integer> winnerSeats;

    /** 死亡顺位（座位） */
    private List<Integer> deathOrder;

    /** 全员终局视图（身份全亮） */
    private List<NmsSeatVO> seats;
}
