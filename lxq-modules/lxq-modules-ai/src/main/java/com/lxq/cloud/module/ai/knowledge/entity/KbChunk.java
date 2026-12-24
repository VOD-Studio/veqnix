package com.lxq.cloud.module.ai.knowledge.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 知识库文档分块 kb_chunk。
 *
 * <p>content 含文档标题与章节路径前缀（既进全文索引也进向量，标题里的词因此能被检索到）。
 * embedding 为 float32 小端序列（已 L2 归一化，余弦相似度即点积），未启用向量模型时为 null。</p>
 *
 * @author lxq
 */
@Data
@TableName("kb_chunk")
public class KbChunk implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long documentId;

    private Integer seq;

    private String content;

    private Integer charCount;

    private byte[] embedding;

    private Integer embeddingDim;

    /** 向量签名（模型标识:维度）：与当前启用的向量模型不一致即为过期向量，不参与检索，需重建索引 */
    private String embeddingModel;

    /** 1 启用 0 停用（停用的分片不参与检索，也不删数据） */
    private Integer enabled;

    /** 1 人工修改或新增过：重新分片会覆盖它，页面据此提示 */
    private Integer edited;

    /** 关联的图片 kb_image.id（图片描述分片专用，文本分片为 null；命中后检索结果可带回图片地址） */
    private Long imageId;
}
