package com.lxq.cloud.module.im.event;

import com.lxq.cloud.module.im.vo.ImMessageVO;

/**
 * 消息持久化成功事件。
 *
 * @param message 已持久化消息
 */
public record ImMessageCreatedEvent(ImMessageVO message, boolean notifyReceiver)
{
    public ImMessageCreatedEvent(ImMessageVO message)
    {
        this(message, true);
    }
}
