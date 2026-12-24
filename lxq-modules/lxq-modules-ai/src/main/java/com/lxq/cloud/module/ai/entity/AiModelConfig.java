package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lxq.cloud.module.ai.base.AiBaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI 模型配置对象 ai_model_config
 *
 * @author lxq
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_model_config")
public class AiModelConfig extends AiBaseEntity
{
    private static final long serialVersionUID = 1L;

    /** 模型显示名称 */
    private String modelName;

    /** 服务商（kimi/dashscope/custom） */
    private String provider;

    /** OpenAI兼容接口地址 */
    private String baseUrl;

    /** API Key */
    private String apiKey;

    /** 模型标识（kimi-k3/qwen-plus等） */
    private String modelCode;

    /** 模型类型（chat 文本对话 / vision 视觉多模态 / embedding 向量），同类型启用互斥 */
    private String modelType;

    /** 温度 */
    private Double temperature;

    /** 最大输出token */
    private Integer maxTokens;

    /** top_p */
    private Double topP;

    /** 向量维度（仅 embedding 类型使用，须与模型实际输出一致） */
    private Integer dimensions;

    /** 备注 */
    private String remark;
}
