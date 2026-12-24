package com.lxq.cloud.module.forum.dto;

import com.lxq.cloud.module.forum.vo.ForumAttachment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 发帖请求。
 *
 * @author lxq
 */
@Data
public class ForumPostCreateRequest
{
    @NotBlank(message = "帖子标题不能为空")
    @Size(max = 150, message = "帖子标题不能超过150个字符")
    private String title;

    /** 正文可空（纯图/视频帖），与 attachments 至少一项非空（服务端校验） */
    private String content;

    /** 媒体附件：图片 ≤9 张、视频 ≤1 个（ForumAttachmentValidator 校验） */
    private List<ForumAttachment> attachments;
}
