package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 斗地主邀请视图（ddz.invite 帧与大厅邀请列表）。
 *
 * @author lxq
 */
@Data
public class DdzInviteVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long roomId;

    private String roomNo;

    private String gameType;

    private String gameName;

    private Integer playerMode;

    /** 已入座人数（前端显示"2/3"） */
    private Integer seatedCount;

    private Long inviterId;

    private String inviterNickName;

    private String inviterAvatar;

    /** PENDING/ACCEPTED/REJECTED/EXPIRED/CANCELED */
    private String status;

    private LocalDateTime expireTime;

    private LocalDateTime createTime;
}
