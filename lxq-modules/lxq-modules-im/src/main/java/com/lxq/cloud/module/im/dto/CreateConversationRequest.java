package com.lxq.cloud.module.im.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 创建或获取一对一会话请求。
 *
 * @author lxq
 */
@Data
public class CreateConversationRequest
{
    @NotNull(message = "目标用户ID不能为空")
    @Positive(message = "目标用户ID不合法")
    private Long userId;
}
