package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 斗地主房间聊天消息视图（room.message 帧；与 GameRoomMessageVO 同构，独立类避免混表）。
 *
 * @author lxq
 */
@Data
public class DdzRoomMessageVO implements Serializable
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
