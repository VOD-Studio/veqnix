package com.lxq.cloud.module.ai.dto;

import lombok.Data;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * AI 对话请求
 *
 * @author lxq
 */
@Data
@Schema(description = "AI 助手流式对话请求")
public class ChatRequest
{
    @Schema(description = "客户端发送幂等键，任务接口必填")
    private String clientRequestId;

    /** 会话ID（为空则新建会话） */
    @Schema(description = "本人会话ID；为空时自动新建")
    private Long sessionId;

    /** 用户问题 */
    @Schema(description = "自然语言问题或修改指令", requiredMode = Schema.RequiredMode.REQUIRED)
    private String question;

    /** 指定目标业务库（可选；为空时由模型根据表结构自动判断） */
    @Schema(description = "普通用户可选 profile/email/resume/public；管理员也可使用配置的数据源键")
    private String datasource;

    /** 附件列表（多模态：kind=image 走视觉模型识别，kind=file 服务端抽文本注入上下文） */
    @Schema(description = "附件列表（kind=image|file；url 为文件服务返回的 /statics/... 相对路径）")
    private List<ChatAttachment> attachments;
}
