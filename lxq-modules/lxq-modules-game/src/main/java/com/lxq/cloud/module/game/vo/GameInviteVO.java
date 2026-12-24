package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 对战邀请出参（大厅"待处理邀请"卡片；邀请人信息平铺 JOIN sys_user）。
 *
 * @author lxq
 */
@Data
public class GameInviteVO
{
    private Long id;

    private Long roomId;

    private String roomNo;

    private String gameType;

    /** 邀请人（房主） */
    private Long inviterId;

    private String inviterUserName;

    private String inviterNickName;

    private String inviterAvatar;

    private String status;

    private LocalDateTime expireTime;

    private LocalDateTime createTime;

    public static GameInviteVO from(com.lxq.cloud.module.game.entity.GameInvite invite)
    {
        GameInviteVO vo = new GameInviteVO();
        vo.setId(invite.getId());
        vo.setRoomId(invite.getRoomId());
        vo.setGameType(invite.getGameType());
        vo.setInviterId(invite.getInviterId());
        vo.setStatus(invite.getStatus());
        vo.setExpireTime(invite.getExpireTime());
        vo.setCreateTime(invite.getCreateTime());
        return vo;
    }
}
