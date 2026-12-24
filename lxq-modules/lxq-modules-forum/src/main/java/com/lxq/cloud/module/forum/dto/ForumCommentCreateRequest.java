package com.lxq.cloud.module.forum.dto;

import com.lxq.cloud.module.forum.vo.ForumAttachment;
import lombok.Data;

import java.util.List;

/**
 * 评论请求（贴吧式扁平楼层，可带"回复@某人"）。
 *
 * @author lxq
 */
@Data
public class ForumCommentCreateRequest
{
    /** 评论内容可空（纯图评论），与 attachments 至少一项非空（服务端校验） */
    private String content;

    /** 图片附件：仅图片且 ≤3 张 */
    private List<ForumAttachment> attachments;

    /** 被回复的评论ID（可选；须为同帖未删除评论） */
    private Long replyToCommentId;
}
