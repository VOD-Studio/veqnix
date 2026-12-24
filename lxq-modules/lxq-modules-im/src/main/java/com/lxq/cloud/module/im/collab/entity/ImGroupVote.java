package com.lxq.cloud.module.im.collab.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * IM 群投票实体（2026-12-09 群协作）。
 *
 * @author lxq
 */
@Data
@TableName("im_group_vote")
public class ImGroupVote implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 投票模式：单选 */
    public static final int MODE_SINGLE = 1;

    /** 投票模式：多选 */
    public static final int MODE_MULTI = 2;

    /** 投票状态：投票中 */
    public static final int STATUS_OPEN = 0;

    /** 投票状态：已截止 */
    public static final int STATUS_CLOSED = 1;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long groupId;

    private Long creatorId;

    private String title;

    /** 投票模式（1单选 2多选） */
    private Integer mode;

    /** 投票状态（0投票中 1已截止） */
    private Integer status;

    /** 截止时间（null 为手动截止；到点由 ImGroupCollabScheduler 自动截止） */
    private LocalDateTime endTime;

    private String delFlag;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
