package com.lxq.cloud.module.game.vo;

import com.lxq.cloud.module.game.werewolf.engine.WerewolfSettlement;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 狼人杀终局明细（werewolf.over 帧 / 详情接口终态同构；全员亮牌）。
 *
 * @author lxq
 */
@Data
public class WerewolfOverVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    /** 胜方阵营（WOLF/GOOD） */
    private String winnerCamp;

    private String winnerCampLabel;

    /** 胜负原因 */
    private String reason;

    /** 总天数 */
    private Integer dayNo;

    /** 全员亮牌（含机器人） */
    private List<WerewolfSettlement.Entry> entries = new java.util.ArrayList<>();
}
