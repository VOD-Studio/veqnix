package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 牛马杀后台对局记录条目。
 *
 * @author lxq
 */
@Data
public class NmsAdminRecordVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    private Integer playerMode;

    private String botLevel;

    private String status;

    private String result;

    private String resultLabel;

    private String winnerCamp;

    private Integer roundNo;

    private Integer moveCount;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;
}
