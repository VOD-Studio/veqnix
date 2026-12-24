package com.lxq.cloud.module.ai.knowledge.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 知识库文档 kb_document。
 *
 * <p>不继承 AiBaseEntity：基类自带的 status 是"0正常 1停用"，与这里的索引状态机（PARSING/EMBEDDING/READY/FAILED）冲突；
 * 启停用独立的 enabled 列。create_time / update_time 由数据库默认值与 ON UPDATE 维护，实体里留空即可。</p>
 *
 * @author lxq
 */
@Data
@TableName("kb_document")
public class KbDocument implements Serializable
{
    private static final long serialVersionUID = 1L;

    public static final String PARSING = "PARSING";
    public static final String EMBEDDING = "EMBEDDING";
    public static final String READY = "READY";
    public static final String FAILED = "FAILED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;

    /** 源文件相对路径 /statics/... */
    private String fileUrl;

    private String fileName;

    private Long fileSize;

    private Integer charCount;

    /** PARSING / EMBEDDING / READY / FAILED */
    private String status;

    private String errorMsg;

    /** 1 启用 0 停用 */
    private Integer enabled;

    private Integer chunkCount;

    /** 分片策略编码（ChunkStrategy），早期入库的文档为 PARAGRAPH */
    private String chunkStrategy;

    /** 分片参数 JSON（长度/重叠/前缀/标题层级/分隔符），重新分片与改名重建时沿用 */
    private String chunkParams;

    private String createBy;

    private Date createTime;

    private Date updateTime;

    /** 列表附加：被手工修改/新增的分片数（非表字段，列表接口填充） */
    @TableField(exist = false)
    private Integer editedChunks;

    /** 列表附加：被停用的分片数（非表字段，列表接口填充） */
    @TableField(exist = false)
    private Integer disabledChunks;

    /** 列表附加：文档图片数（非表字段，列表接口填充） */
    @TableField(exist = false)
    private Integer imageCount;

    /** 列表附加：识别失败的图片数（非表字段，列表接口填充；未启用视觉模型时等于全部图片数） */
    @TableField(exist = false)
    private Integer imageFailedCount;
}
