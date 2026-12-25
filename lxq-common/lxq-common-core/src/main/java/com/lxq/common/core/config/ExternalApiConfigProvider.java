package com.lxq.common.core.config;

import java.util.Map;
import java.util.Optional;

/**
 * 统一读取「模型配置（ai_model_config）」中管理的外部 API 与多模态模型配置。
 * 供邮件天气、群机器人搜索/多模态、聊天语音转文字等模块跨模块只读消费，避免循环依赖。
 */
public interface ExternalApiConfigProvider
{
    String BUILTIN_TAVILY_SEARCH = "tavily_search";
    String BUILTIN_DEEPSEEK_SEARCH = "deepseek_search";
    String BUILTIN_QWEATHER = "qweather";
    String BUILTIN_MEDIA_IMAGE = "media_image";
    String BUILTIN_MEDIA_VIDEO = "media_video";
    String BUILTIN_MEDIA_VOICE = "media_voice";
    String BUILTIN_MEDIA_TRANSCRIBE = "media_transcribe";
    String BUILTIN_MEDIA_VIDEO_VISION = "media_video_vision";

    record ApiSpec(
            String builtinCode,
            String modelType,
            String modelName,
            String provider,
            String baseUrl,
            String apiKey,
            String modelCode,
            Map<String, String> extra,
            boolean enabled)
    {
        public String extraValue(String key, String fallback)
        {
            if (extra == null || key == null)
            {
                return fallback == null ? "" : fallback;
            }
            String value = extra.get(key);
            return (value == null || value.isBlank()) ? (fallback == null ? "" : fallback) : value.trim();
        }
    }

    /** 按内置编码获取当前模型配置（无论启用或停用均返回，供调用方区分"显式停用"与"尚未落库"）。 */
    Optional<ApiSpec> byBuiltinCode(String builtinCode);

    /** 按模型类型获取当前启用的配置（如 image / video / voice / transcribe / video_vision）。 */
    Optional<ApiSpec> activeByType(String modelType);

    /** 判断该类型在模型配置表中是否存在任何行（用于区分"管理员显式全部停用"与"从未配置"）。 */
    default boolean hasAnyByType(String modelType)
    {
        return activeByType(modelType).isPresent();
    }
}
