package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 后台麻将记录行（列表/详情头）。
 *
 * @author lxq
 */
@Data
public class MahjongAdminRecordVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    private String status;

    private String statusLabel;

    private String result;

    private String resultLabel;

    private Integer winnerSeat;

    private Integer includeHonors;

    private String ruleSummary;

    private Integer turnNo;

    private Integer moveCount;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;
}
