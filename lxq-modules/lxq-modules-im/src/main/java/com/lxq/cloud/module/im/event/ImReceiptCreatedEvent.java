package com.lxq.cloud.module.im.event;

import com.lxq.cloud.module.im.vo.ImReceiptVO;

/**
 * 回执持久化成功事件。
 *
 * @param targetUserId 回执接收用户
 * @param receipt 回执内容
 */
public record ImReceiptCreatedEvent(Long targetUserId, ImReceiptVO receipt)
{
}
