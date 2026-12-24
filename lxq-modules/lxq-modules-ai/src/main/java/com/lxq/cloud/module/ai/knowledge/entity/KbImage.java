package com.lxq.cloud.module.ai.knowledge.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 知识库文档图片 kb_image。
 *
 * <p>docx 内嵌位图提取落盘（/statics/kb/…，匿名可访问——与源文档同级暴露，源文件本就在 /statics 下），
 * 由视觉模型生成一段中文描述；描述同时组装成 kb_chunk 里的图片分片（image_id 关联）参与检索。
 * content_hash 为图片字节 SHA-256：重新分片时相同图片复用已有描述，不重复调视觉模型。</p>
 *
 * @author lxq
 */
@Data
@TableName("kb_image")
public class KbImage implements Serializable
{
    private static final long serialVersionUID = 1L;

    public static final String PENDING = "PENDING";

    public static final String READY = "READY";

    public static final String FAILED = "FAILED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long documentId;

    /** 图片相对路径 /statics/kb/xxx.png */
    private String fileUrl;

    /** docx 内的原文件名（如 image1.png） */
    private String fileName;

    private String mime;

    private Long sizeBytes;

    /** 图片字节 SHA-256（十六进制），(document_id, content_hash) 唯一 */
    private String contentHash;

    /** 视觉模型生成的中文描述（亦是图片分片正文） */
    private String description;

    /** PENDING 待识别 / READY 已识别 / FAILED 识别失败（未启用视觉模型也算 FAILED，原因写明） */
    private String status;

    private String errorMsg;

    private Date createTime;

    private Date updateTime;
}
