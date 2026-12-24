package com.lxq.cloud.module.im.collab.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * IM 群任务实体（2026-12-09 群协作）。
 *
 * @author lxq
 */
@Data
@TableName("im_group_task")
public class ImGroupTask implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 任务状态：进行中 */
    public static final int STATUS_ACTIVE = 0;

    /** 任务状态：已完结 */
    public static final int STATUS_FINISHED = 1;

    /** 任务状态：已取消 */
    public static final int STATUS_CANCELLED = 2;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long groupId;

    private Long creatorId;

    private String title;

    private String description;

    /** 提醒时间（null 为不提醒；到点由 ImGroupCollabScheduler 推送并置 remindSent） */
    private LocalDateTime remindTime;

    /** 提醒是否已发送（防重复推送） */
    private Boolean remindSent;

    /** 任务状态（0进行中 1已完结 2已取消） */
    private Integer status;

    private String delFlag;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
