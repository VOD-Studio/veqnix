package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;

/** 本人会话置顶状态，单聊和群聊使用各自的会话标识。 */
public record ImConversationPinVO(Long conversationId, Long groupId,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS") LocalDateTime pinnedAt)
{
}
