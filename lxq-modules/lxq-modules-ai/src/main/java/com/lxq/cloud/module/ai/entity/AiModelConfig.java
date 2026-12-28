package com.lxq.cloud.module.ai.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lxq.cloud.module.ai.base.AiBaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * AI 模型与外部 API 配置对象 ai_model_config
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

    /** 服务商（kimi/dashscope/deepseek/tavily/qweather/custom） */
    private String provider;

    /** 接口地址 */
    private String baseUrl;

    /** API Key 或私钥 PEM */
    private String apiKey;

    /** 模型标识（kimi-k3/qwen-plus/tavily-search 等） */
    private String modelCode;

    /** 类型（chat/vision/embedding/search/weather/image/video/voice/transcribe/video_vision） */
    private String modelType;

    /** 温度 */
    private Double temperature;

    /** 最大输出token */
    private Integer maxTokens;

    /** top_p */
    private Double topP;

    /** 向量维度（仅 embedding 类型使用，须与模型实际输出一致） */
    private Integer dimensions;

    /** 是否系统内置固定项（true 时不允许删除，固定接口仅允许改密钥/参数） */
    private Boolean isBuiltin;

    /** 系统内置编码（tavily_search/deepseek_search/qweather/media_image 等） */
    private String builtinCode;

    /** 扩展配置 JSON（如和风天气 kid/sub、语音合成 voice 音色） */
    private String extraConfig;

    /** 是否经站点出站代理访问（仅 chat/vision/embedding；站点未配置 AI_MODEL_PROXY_URL 时不可开启） */
    private Boolean useProxy;

    /** 是否按 OpenAI 推理模型发送参数：max_completion_tokens，不带温度与 top_p（仅 chat/vision） */
    private Boolean isReasoning;

    /** 备注 */
    private String remark;

    /** 运行时密钥来源展示（db / legacy / env / none），不落库 */
    @TableField(exist = false)
    private String keySource;

    /** 是否为系统定死端点的内置项（前端据此只放开密钥与备注编辑），不落库 */
    @TableField(exist = false)
    private Boolean fixedEndpoint;
}
