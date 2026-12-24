package com.lxq.cloud.module.im.group.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 撤回群消息请求。
 *
 * @author lxq
 */
@Data
public class RevokeGroupMessageRequest
{
    @NotNull(message = "消息ID不能为空")
    @Positive(message = "消息ID不合法")
    private Long messageId;
}
