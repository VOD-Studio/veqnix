package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lxq.cloud.module.ai.base.AiBaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI 敏感词对象 ai_sensitive_word
 *
 * @author lxq
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_sensitive_word")
public class AiSensitiveWord extends AiBaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 敏感词 */
    private String word;

    /** 备注 */
    private String remark;
}
