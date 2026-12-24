package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 牛马杀邀请视图（nms.invite 帧 / 邀请列表；复用 game_invite 表）。
 *
 * @author lxq
 */
@Data
public class NmsInviteVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long roomId;

    private String roomNo;

    private String gameType;

    private String gameName;

    private Integer playerMode;

    /** 已入座人数（前端显示"2/6"） */
    private Integer seatedCount;

    private Long inviterId;

    private String inviterNickName;

    private String inviterAvatar;

    /** PENDING/ACCEPTED/REJECTED/EXPIRED/CANCELED */
    private String status;

    private java.time.LocalDateTime expireTime;

    private java.time.LocalDateTime createTime;
}
