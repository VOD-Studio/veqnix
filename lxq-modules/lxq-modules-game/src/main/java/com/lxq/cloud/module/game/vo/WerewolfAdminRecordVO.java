package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 后台狼人杀记录行（列表/详情头）。
 *
 * @author lxq
 */
@Data
public class WerewolfAdminRecordVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    private String status;

    private String statusLabel;

    private String result;

    private String resultLabel;

    private Integer playerCount;

    private Integer dayNo;

    private String ruleSummary;



    private Integer moveCount;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;
}
