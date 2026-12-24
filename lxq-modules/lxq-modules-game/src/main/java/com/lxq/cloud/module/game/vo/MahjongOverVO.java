package com.lxq.cloud.module.game.vo;

import com.lxq.cloud.module.game.mahjong.engine.MahjongFanItem;
import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 终局明细（mahjong.over 帧 / 快照 over 字段）：番型拆解 + 四家亮牌 + 分值。
 *
 * @author lxq
 */
@Data
public class MahjongOverVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    /** true=流局 */
    private Boolean draw;

    private Integer winnerSeat;

    /** 点炮者座位，自摸或流局时为空 */
    private Integer discarderSeat;

    private String winnerName;

    private List<MahjongFanItem> fans = new ArrayList<>();

    private Integer totalFan;

    private Integer perLoser;

    private Integer baseScore;

    private String endReason;

    private Integer wallLeft;

    /** 四家亮牌（hand 填充） */
    private List<MahjongSeatVO> seats = new ArrayList<>();

    /** 各座位分值变动（下标=座位） */
    private List<Integer> deltas = new ArrayList<>();
}
