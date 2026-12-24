package com.lxq.cloud.module.im.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 标记会话消息已读请求。
 *
 * @author lxq
 */
@Data
public class ReadMessagesRequest
{
    @NotNull(message = "会话ID不能为空")
    @Positive(message = "会话ID不合法")
    private Long conversationId;
}
