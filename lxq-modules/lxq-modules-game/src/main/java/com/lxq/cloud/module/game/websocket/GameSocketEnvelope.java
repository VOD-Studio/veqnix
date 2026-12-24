package com.lxq.cloud.module.game.websocket;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 游戏 WebSocket 统一消息信封（与 im 的 {type, data} 同构）。
 *
 * @author lxq
 */
@Data
@AllArgsConstructor
public class GameSocketEnvelope
{
    private String type;

    private Object data;
}
