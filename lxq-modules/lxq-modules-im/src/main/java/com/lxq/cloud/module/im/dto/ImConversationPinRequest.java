package com.lxq.cloud.module.im.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class ImConversationPinRequest
{
    @NotNull(message = "请提供会话置顶状态")
    private Boolean pinned;
}
