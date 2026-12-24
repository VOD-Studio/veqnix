package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 斗地主房间列表项（大厅进行中/开放房间/我的历史通用；seats 精简无牌数据）。
 *
 * @author lxq
 */
@Data
public class DdzRoomItemVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    /** 谁能加入（PUBLIC/FRIEND/CODE） */
    private String accessMode;

    /** 约定总局数，单局为空 */
    private Integer matchRounds;

    /** 当前第几局，单局为空 */
    private Integer matchRound;

    private Integer playerMode;

    private String status;

    private String result;

    private String resultLabel;

    private Integer multiplier;

    private Integer roundNo;

    /** 我的座位（-1=非成员，大厅开放房间视角） */
    private Integer mySeat;

    /** 我的角色（0未定 1地主 2农民） */
    private Integer myRole;

    /** 我是否胜方 */
    private Boolean myWinner;

    private Integer landlordSeat;

    private List<DdzSeatVO> seats;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;
}
