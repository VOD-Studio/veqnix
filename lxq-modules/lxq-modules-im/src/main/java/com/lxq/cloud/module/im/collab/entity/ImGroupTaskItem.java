package com.lxq.cloud.module.im.collab.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 群任务清单项，doneBy 为空表示未完成。 */
@Data
@TableName("im_group_task_item")
public class ImGroupTaskItem
{
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    private Integer sortNo;

    private String content;

    /** 负责人，空为任何人都可以完成 */
    private Long assigneeId;

    private Long doneBy;

    private LocalDateTime doneTime;
}
