package com.lxq.cloud.module.game.dto;

import lombok.Data;

/**
 * WS 上行房间动作帧 data（resign / rematch；WS 不挂 jakarta 校验，handler 手判，与 im 同款）。
 *
 * @author lxq
 */
@Data
public class WsRoomActionRequest
{
    private Long roomId;
}
