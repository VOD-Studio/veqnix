package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 麻将房间聊天消息。
 *
 * @author lxq
 */
@Data
public class MahjongRoomMessageVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long roomId;

    private Long senderId;

    private String senderNickName;

    private String senderAvatar;

    private String content;

    private LocalDateTime createTime;
}
