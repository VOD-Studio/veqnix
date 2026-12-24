package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 后台狼人杀对局明细（记录头 + 全员亮身份座位 + 完整审计时间线）。
 *
 * @author lxq
 */
@Data
public class WerewolfAdminRecordDetailVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private WerewolfAdminRecordVO record;

    private List<WerewolfSeatVO> seats = new ArrayList<>();

    private List<WerewolfMoveVO> moves = new ArrayList<>();

    /** 终局分值变动（下标=座位；未结算 null） */

    private String endReason;
}
