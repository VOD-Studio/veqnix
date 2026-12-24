package com.lxq.cloud.module.im.group.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 群已读请求。
 *
 * @author lxq
 */
@Data
public class ReadGroupRequest
{
    @NotNull(message = "群ID不能为空")
    @Positive(message = "群ID不合法")
    private Long groupId;
}
