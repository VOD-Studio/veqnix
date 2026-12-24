package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 对局内聊天消息出参（房间页聊天区 + WS room.message 帧）。
 *
 * @author lxq
 */
@Data
public class GameRoomMessageVO
{
    private Long id;

    private Long roomId;

    private Long senderId;

    private String senderUserName;

    private String senderNickName;

    private String senderAvatar;

    private String content;

    private LocalDateTime createTime;
}
