package com.lxq.cloud.module.im.collab.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 发布任务时的一条清单。 */
@Data
public class GroupTaskItemRequest
{
    @NotBlank(message = "清单内容不能为空")
    @Size(max = 60, message = "清单内容不能超过60个字符")
    private String content;

    /** 负责人，须为本站在群成员；空为任何人都可以完成 */
    private Long assigneeId;
}
