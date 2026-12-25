package com.lxq.cloud.module.im.collab.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 创建群任务请求：需要确认的对象默认为创建时刻全体在群成员。
 *
 * @author lxq
 */
@Data
public class CreateGroupTaskRequest
{
    /** 手工创建沿用本站默认值，群机器人在跨站群创建时显式选择共享。 */
    private boolean federated;

    /** 任务标题（1~60字符） */
    @NotBlank(message = "任务标题不能为空")
    @Size(max = 60, message = "任务标题不能超过60个字符")
    private String title;

    /** 任务说明（0~500字符，可空） */
    @Size(max = 500, message = "任务说明不能超过500个字符")
    private String description;

    /** 提醒时间（可空为不提醒；须晚于当前时间） */
    private LocalDateTime remindTime;

    /** 清单（可空，最多20条）；跨站任务不支持清单 */
    @Valid
    @Size(max = 20, message = "清单不能超过20条")
    private List<GroupTaskItemRequest> items;
}
