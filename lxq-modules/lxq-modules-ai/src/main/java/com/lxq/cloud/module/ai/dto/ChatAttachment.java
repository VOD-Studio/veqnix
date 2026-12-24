package com.lxq.cloud.module.ai.dto;

import lombok.Data;

/**
 * AI 对话附件（多模态）：图片走视觉模型识别，文档由服务端抽取文本注入上下文。
 * 该结构同时是前端两处入口、ai_message.attachments 落库、历史占位符描述的统一契约。
 *
 * @author lxq
 */
@Data
public class ChatAttachment
{
    /** 附件类型：image 图片（送视觉模型）/ file 文档（抽文本注入） */
    private String kind;

    /** 显示文件名（含扩展名） */
    private String name;

    /** 文件服务相对路径（/statics/yyyy/MM/dd/xxx.ext；服务端归一后存储） */
    private String url;

    /** 文件字节数 */
    private Long size;
}
