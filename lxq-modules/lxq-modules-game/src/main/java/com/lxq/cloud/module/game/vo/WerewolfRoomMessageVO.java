package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 狼人杀房间聊天消息（白天公共频道；夜晚聊天走 WS 瞬态帧不入库）。
 *
 * @author lxq
 */
@Data
public class WerewolfRoomMessageVO implements Serializable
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
