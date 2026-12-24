package com.lxq.cloud.module.game.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 牛马杀房间聊天视图。
 *
 * @author lxq
 */
@Data
public class NmsRoomMessageVO implements Serializable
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
