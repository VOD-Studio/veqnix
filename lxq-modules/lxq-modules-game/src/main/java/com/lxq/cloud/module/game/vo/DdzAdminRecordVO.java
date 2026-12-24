package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 后台斗地主对局记录（列表行；seats 由 service 批量装配）。
 *
 * @author lxq
 */
@Data
public class DdzAdminRecordVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    private Integer playerMode;

    private String status;

    private String result;

    private String resultLabel;

    private Integer multiplier;

    private Integer springFlag;

    private Integer roundNo;

    private Integer moveCount;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    /** 座位（含玩家、角色、叫分、胜负） */
    private List<DdzSeatVO> seats;
}
