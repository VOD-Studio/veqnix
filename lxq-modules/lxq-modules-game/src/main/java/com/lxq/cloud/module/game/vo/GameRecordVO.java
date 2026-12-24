package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 后台对局记录列表行（管理员视角：全部状态可见）。
 *
 * @author lxq
 */
@Data
public class GameRecordVO
{
    private Long roomId;

    private String roomNo;

    private String gameType;

    private String status;

    private String result;

    private Long winnerId;

    private Integer boardSize;

    private Integer moveCount;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    private Long blackPlayerId;

    private String blackUserName;

    private String blackNickName;

    private String blackAvatar;

    private Long whitePlayerId;

    private String whiteUserName;

    private String whiteNickName;

    private String whiteAvatar;

    /** 胜者昵称（服务端按 winnerId 取黑白双方昵称填充；平局/未终局为空） */
    private String winnerNickName;
}
