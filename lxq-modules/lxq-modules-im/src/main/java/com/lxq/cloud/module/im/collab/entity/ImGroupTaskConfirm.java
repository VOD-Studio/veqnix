package com.lxq.cloud.module.im.collab.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * IM 群任务确认记录实体：建任务时按当期在群成员快照预插行，
 * 已确认/未确认名单直接按 confirmed 列查询（后续入群成员不在名单内）。
 *
 * @author lxq
 */
@Data
@TableName("im_group_task_confirm")
public class ImGroupTaskConfirm implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    private Long userId;

    /** 是否已确认（0待确认 1已确认） */
    private Boolean confirmed;

    private LocalDateTime confirmTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
