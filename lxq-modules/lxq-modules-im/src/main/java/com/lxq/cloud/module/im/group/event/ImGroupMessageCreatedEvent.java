package com.lxq.cloud.module.im.group.event;

import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;

import java.util.List;

/**
 * 群消息持久化成功事件。
 *
 * @param message 已持久化群消息
 * @param memberIds 推送目标快照（事务内查出的在群成员，含发送者供其多端同步）；
 *                  必须随事件携带——AFTER_COMMIT 阶段群可能已解散/成员已退出，现查会失真
 */
public record ImGroupMessageCreatedEvent(ImGroupMessageVO message, List<Long> memberIds)
{
}
