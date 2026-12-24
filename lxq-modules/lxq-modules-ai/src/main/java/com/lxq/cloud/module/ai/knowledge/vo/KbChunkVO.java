package com.lxq.cloud.module.ai.knowledge.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 后台「查看分片」的一行。不带 BLOB，只带向量状态。
 *
 * @author lxq
 */
@Data
public class KbChunkVO implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long documentId;

    /** 在文档中的顺序（从 0 起） */
    private Integer seq;

    private String content;

    private Integer charCount;

    /** 1 启用 0 停用 */
    private Integer enabled;

    /** 1 人工修改或新增过（重新分片会覆盖） */
    private Integer edited;

    /** 图片分片的图片地址（/statics/kb/…，文本分片为 null）——后台据此显示缩略图 */
    private String imageUrl;

    private Integer embeddingDim;

    private String embeddingModel;

    /** NONE 无向量 / OK 与当前向量模型一致 / STALE 与当前模型不一致（或当前未启用向量模型） */
    private String vectorStatus;
}
