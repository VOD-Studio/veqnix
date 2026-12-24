package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lxq.cloud.module.ai.base.AiBaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI 会话对象 ai_session
 *
 * @author lxq
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_session")
public class AiSession extends AiBaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 所属用户ID */
    private Long userId;

    /** 会话名称 */
    private String sessionName;

    /** 历史上下文摘要（数据蒸馏结果） */
    private String contextSummary;

    /** 消息总数 */
    private Integer messageCount;
}
