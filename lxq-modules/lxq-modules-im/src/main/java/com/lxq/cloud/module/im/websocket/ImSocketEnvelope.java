package com.lxq.cloud.module.im.websocket;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * WebSocket 统一消息信封。
 *
 * @author lxq
 */
@Data
@AllArgsConstructor
public class ImSocketEnvelope
{
    private String type;

    private Object data;
}
