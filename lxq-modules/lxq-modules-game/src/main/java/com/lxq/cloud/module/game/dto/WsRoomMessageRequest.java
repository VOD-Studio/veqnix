package com.lxq.cloud.module.game.dto;

import lombok.Data;

/**
 * WS 上行对局内聊天帧 data（room_message；WS 不挂 jakarta 校验，handler 手判，与 im 同款）。
 *
 * @author lxq
 */
@Data
public class WsRoomMessageRequest
{
    private Long roomId;

    private String content;
}
