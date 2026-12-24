package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 麻将对战邀请（复用 game_invite 表）。
 *
 * @author lxq
 */
@Data
public class MahjongInviteVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long roomId;

    private String roomNo;

    private String gameType;

    private String gameName;

    private String status;

    private LocalDateTime expireTime;

    private LocalDateTime createTime;

    private Long inviterId;

    private String inviterNickName;

    private String inviterAvatar;

    private Integer seatedCount;
}
