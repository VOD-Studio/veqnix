package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lxq.cloud.module.ai.base.AiBaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI 消息对象 ai_message
 *
 * @author lxq
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_message")
public class AiMessage extends AiBaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 会话ID */
    private Long sessionId;

    /** 发送用户ID */
    private Long userId;

    /** 角色：user/assistant */
    private String role;

    /** 消息内容（可含 ```echarts 图表代码块） */
    private String content;

    /** 深度思考内容（reasoning_content 字段 / content 内联 <think> 标签块的剥离结果） */
    private String reasoningContent;

    /** 过程步骤JSON数组 [{seq,text,ts}]（status 事件流落库，历史回放思考面板用） */
    private String stepsJson;

    /** 本次消息消耗 token 数 */
    private Integer tokenUsage;

    /** 本轮对话执行的 SQL（审计用） */
    private String sqlExecuted;

    /** 附件元数据JSON数组 [{kind,name,url,size}]（kind=image|file，url 为 /statics/... 相对路径） */
    private String attachments;
}
