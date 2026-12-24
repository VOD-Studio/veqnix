package com.lxq.cloud.module.ai.knowledge.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 检索命中的文档块（关键词路 / 向量路 / 融合结果共用）。
 *
 * @author lxq
 */
@Data
public class KbChunkHit implements Serializable
{
    private static final long serialVersionUID = 1L;

    private Long chunkId;

    private Long documentId;

    private Integer seq;

    private String title;

    private String fileName;

    private String content;

    /** 图片分片的图片地址（/statics/kb/…，文本分片为 null）——工具结果据此让模型在回答里嵌图 */
    private String imageUrl;

    /** 本路得分：关键词路为 FULLTEXT 相关度，向量路为余弦相似度，融合结果为 RRF 分 */
    private Double score;

    /** 在关键词路中的名次（从 1 起，未入围为 null） */
    private Integer keywordRank;

    /** 在向量路中的名次（从 1 起，未入围为 null） */
    private Integer vectorRank;
}
