package com.lxq.cloud.module.im.group.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 保存群公告，空串表示清空。 */
@Data
public class UpdateGroupAnnouncementRequest
{
    @NotNull(message = "群公告内容不能为空值")
    private String content;
}
