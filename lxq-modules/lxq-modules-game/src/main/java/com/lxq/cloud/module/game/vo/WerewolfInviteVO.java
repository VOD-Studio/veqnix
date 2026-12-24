package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 狼人杀对战邀请（复用 game_invite 表）。
 *
 * @author lxq
 */
@Data
public class WerewolfInviteVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long inviterId;

    private Long roomId;

    private String roomNo;

    private String gameType;

    private String gameName;

    private String status;

    private LocalDateTime expireTime;

    private LocalDateTime createTime;

    /** 已入座人数（前端显示 n/板子人数） */
    private Integer seatedCount;

    private String inviterNickName;

    private String inviterAvatar;
}
