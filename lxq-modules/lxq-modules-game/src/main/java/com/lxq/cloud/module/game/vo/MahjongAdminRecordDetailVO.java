package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 后台麻将对局明细（记录头 + 四家亮牌座位 + 完整审计时间线）。
 *
 * @author lxq
 */
@Data
public class MahjongAdminRecordDetailVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private MahjongAdminRecordVO record;

    private List<MahjongSeatVO> seats = new ArrayList<>();

    private List<MahjongMoveVO> moves = new ArrayList<>();

    /** 终局分值变动（下标=座位；未结算 null） */
    private List<Integer> deltas;

    private String endReason;
}
