package com.lxq.cloud.module.im.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 撤回消息请求。
 *
 * @author lxq
 */
@Data
public class RevokeMessageRequest
{
    /** 要撤回的消息ID（本人发送、2 分钟内） */
    @NotNull(message = "消息ID不能为空")
    @Positive(message = "消息ID不合法")
    private Long messageId;
}
