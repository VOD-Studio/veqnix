package com.lxq.cloud.module.forum.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 论坛评论实体（两层结构：楼层 + 层内回复，抖音式，最深两层）。
 *
 * @author lxq
 */
@Data
@TableName("forum_comment")
public class ForumComment implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long commentId;

    private Long postId;

    private Long userId;

    /** 楼层号：仅顶层评论分配（帖内从 1 递增，逻辑删除不回收）；层内回复为 null 不占楼 */
    private Integer floor;

    /** 所属根评论ID：顶层为 null；回复的回复仍挂同一根（最深两层） */
    private Long rootCommentId;

    /** 直接被回复的评论ID（层内回复展示"回复@某人"用） */
    private Long replyToCommentId;

    /** 被回复用户ID（冗余，免二次取楼） */
    private Long replyToUserId;

    /** 评论内容可空（纯图评论），与 attachments 至少一项非空 */
    private String content;

    /** 图片附件 JSON 数组文本（评论仅支持图片） */
    private String attachments;

    /** 删除标志（0存在 2删除） */
    private String delFlag;

    private String createBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
