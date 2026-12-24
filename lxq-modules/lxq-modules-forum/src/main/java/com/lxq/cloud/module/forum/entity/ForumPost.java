package com.lxq.cloud.module.forum.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 论坛帖子实体。
 *
 * @author lxq
 */
@Data
@TableName("forum_post")
public class ForumPost implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long postId;

    /** 发帖用户ID（平台 sys_user，2026-09-10 库合并后同库，不建外键） */
    private Long userId;

    private String title;

    /** 正文可空（纯图/视频帖），与 attachments 至少一项非空 */
    private String content;

    /** 媒体附件 JSON 数组文本 [{kind,url,size,name}]，url 为 /statics/ 相对路径 */
    private String attachments;

    private Integer commentCount;

    /** 删除标志（0存在 2删除），逻辑删除 */
    private String delFlag;

    private String createBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
