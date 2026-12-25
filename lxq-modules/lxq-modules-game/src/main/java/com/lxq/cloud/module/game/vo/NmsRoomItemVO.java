package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 牛马杀房间条目（大厅/历史通用）。
 *
 * @author lxq
 */
@Data
public class NmsRoomItemVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long roomId;

    private String roomNo;

    /** 谁能加入（PUBLIC/FRIEND/CODE） */
    private String accessMode;

    private Integer playerMode;

    private String botLevel;

    private String status;

    private Integer roundNo;

    private String result;

    private String resultLabel;

    private String winnerCamp;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    /** 成员（大厅卡片） */
    private List<NmsSeatVO> seats;

    /** 我的座位（-1=未入座） */
    private Integer mySeat;

    /** 我是否胜方（历史） */
    private Boolean myWinner;

    /** 我的身份（历史可见） */
    private String myRole;
}
