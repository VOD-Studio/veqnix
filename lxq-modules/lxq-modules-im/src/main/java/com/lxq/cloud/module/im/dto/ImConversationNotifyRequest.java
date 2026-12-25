package com.lxq.cloud.module.im.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class ImConversationNotifyRequest
{
    /** true 开启免打扰，false 恢复提醒 */
    @NotNull(message = "请提供免打扰状态")
    private Boolean muted;
}
