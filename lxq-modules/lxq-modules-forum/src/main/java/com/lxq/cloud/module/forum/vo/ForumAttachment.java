package com.lxq.cloud.module.forum.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 帖子/评论媒体附件（对应 attachments JSON 数组元素，与 AI 模块 ai_message.attachments 同款）。
 *
 * <p>url 一律为 /statics/yyyy/MM/dd/xxx.ext 相对路径（/file/upload 返回原样入库，
 * 不含主机名，环境迁移不失联；入库前由 ForumAttachmentValidator 校验）。
 *
 * @author lxq
 */
@Data
public class ForumAttachment implements Serializable
{
    private static final long serialVersionUID = 1L;

    /** 附件类型：image 图片 / video 视频（评论仅允许 image） */
    private String kind;

    /** 相对路径 /statics/... */
    private String url;

    /** 文件字节数（客户端上报，入库校验上限） */
    private Long size;

    /** 原始文件名（展示用，可选） */
    private String name;
}
