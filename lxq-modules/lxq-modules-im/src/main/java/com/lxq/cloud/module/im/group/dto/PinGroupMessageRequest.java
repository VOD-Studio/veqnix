package com.lxq.cloud.module.im.group.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/** 置顶一条群内消息。 */
@Data
public class PinGroupMessageRequest
{
    @NotNull(message = "消息ID不能为空")
    @Positive(message = "消息ID不合法")
    private Long messageId;
}
