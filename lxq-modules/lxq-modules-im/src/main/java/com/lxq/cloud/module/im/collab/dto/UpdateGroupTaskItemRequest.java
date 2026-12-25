package com.lxq.cloud.module.im.collab.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 勾选或取消勾选清单项。 */
@Data
public class UpdateGroupTaskItemRequest
{
    @NotNull(message = "完成状态不能为空")
    private Boolean done;
}
