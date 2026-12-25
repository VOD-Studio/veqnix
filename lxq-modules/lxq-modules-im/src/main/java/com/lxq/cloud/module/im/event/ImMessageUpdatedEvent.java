package com.lxq.cloud.module.im.event;

import com.lxq.cloud.module.im.vo.ImMessageVO;

import java.util.List;

/**
 * 已有单聊消息的附加内容变化（如表情回应），不产生未读和通知。
 *
 * @param message 变化后的消息
 * @param targetUserIds 仍能看到该消息的用户
 */
public record ImMessageUpdatedEvent(ImMessageVO message, List<Long> targetUserIds)
{
}
