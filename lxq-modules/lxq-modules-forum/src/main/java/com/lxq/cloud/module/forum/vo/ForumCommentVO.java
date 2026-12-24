package com.lxq.cloud.module.forum.vo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 评论视图（两层结构：楼层评论带层内回复列表，回复的回复仍挂同一根）。
 *
 * @author lxq
 */
@Data
public class ForumCommentVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long commentId;

    private Long postId;

    private Long userId;

    private String userName;

    private String nickName;

    private String avatar;

    /** 楼层号：顶层评论才有，层内回复为 null */
    private Integer floor;

    /** 所属根评论ID（顶层为 null；前端据此把新回复挂回所属楼层） */
    private Long rootCommentId;

    private Long replyToCommentId;

    /** 被回复评论的作者ID（门户端"回复 @某人"按查看者备注映射展示名用） */
    private Long replyToUserId;

    /** 被回复评论的楼层（仅展示用） */
    private Integer replyToFloor;

    private String replyToNickName;

    private String content;

    /** 服务端由 attachmentsJson 解析出的图片附件列表 */
    private List<ForumAttachment> attachments;

    /** SQL 原文传输字段，接口不输出 */
    @JsonIgnore
    private String attachmentsJson;

    private LocalDateTime createTime;

    /** 层内回复总数（仅顶层评论） */
    private Integer replyCount;

    /** 层内回复列表（仅顶层评论，按时间升序；分页接口填充） */
    private List<ForumCommentVO> replies;
}
