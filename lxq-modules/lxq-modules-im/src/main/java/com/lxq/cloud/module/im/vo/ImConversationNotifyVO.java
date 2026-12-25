package com.lxq.cloud.module.im.vo;

/** 本人会话的免打扰状态，单聊和群聊使用各自的会话标识。 */
public record ImConversationNotifyVO(Long conversationId, Long groupId, boolean muted)
{
}
