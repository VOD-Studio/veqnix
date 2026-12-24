package com.lxq.cloud.module.im.vo;

/** 单聊或群聊在当前账号下的可见性变更。 */
public record ImVisibilityVO(Long conversationId, Long groupId, Long messageId, boolean hidden)
{
}
