package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.mapper.AiModelConfigMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 大模型运行时管理器：维护"当前生效模型"的 JVM 缓存，支撑数据库驱动的模型热切换。
 * <p>
 * 解析顺序：ai_model_config 中 status='0' 的启用行 → 无启用行时回退 Nacos spring.ai.openai.*
 * 兜底配置（未配置=维持原行为，平滑迁移）。refresh() 在每次配置写操作后调用，
 * 另有 30s 定时轮询兜底（多实例部署下其他实例也能在延时内收敛）。
 * 构建失败（如 base-url 非法）保留旧引用仅记日志，不影响存量对话。
 * <p>
 * 三类型模型：chat（文本对话，上述兜底语义）、vision（视觉多模态，启用互斥同样按类型收窄，
 * 但无兜底——未启用即视为"平台不支持图片识别"，含图消息自动降级为文字作答）、
 * embedding（向量模型，知识库检索用；同样无兜底——未启用即视为"知识库仅关键词检索"）。
 *
 * @author lxq
 */
@Service
public class AiModelManager
{
    private static final Logger log = LoggerFactory.getLogger(AiModelManager.class);
    private static final String FALLBACK_SOURCE = "NACOS兜底";

    /** 阿里云百炼（DashScope）OpenAI 兼容端点前缀（spring-ai 会自动拼 /v1/chat/completions，勿带 /v1 结尾） */
    public static final String DASHSCOPE_BASE_URL = "https://dashscope.aliyuncs.com/compatible-mode";

    /** Kimi OpenAI 兼容端点（Code 订阅） */
    public static final String KIMI_BASE_URL = "https://api.kimi.com/coding";

    private final AiModelConfigMapper mapper;

    /** Nacos 兜底配置（未配置数据库模型时使用，值迁自原 ChatModelConfig） */
    @Value("${spring.ai.openai.api-key:missing-kimi-api-key}")
    private String fallbackApiKey;

    @Value("${spring.ai.openai.base-url:https://api.kimi.com/coding}")
    private String fallbackBaseUrl;

    @Value("${spring.ai.openai.chat.options.model:kimi-k3}")
    private String fallbackModel;

    @Value("${spring.ai.openai.chat.options.temperature:1.0}")
    private double fallbackTemperature;

    @Value("${spring.ai.openai.chat.options.max_tokens:8192}")
    private int fallbackMaxTokens;

    @Value("${spring.ai.openai.chat.options.top_p:0.95}")
    private Double fallbackTopP;

    /** 切换时原子替换生效配置，进行中的请求继续用旧模型收尾。 */
    private volatile ConfiguredModel current;
    private volatile ConfiguredModel visionCurrent;

    private record ModelSettings(String baseUrl, String apiKey, String modelCode,
                                 Double temperature, Integer maxTokens, Double topP)
    {
        private ModelSettings(AiModelConfig row)
        {
            this(row.getBaseUrl(), row.getApiKey(), row.getModelCode(), row.getTemperature(),
                    row.getMaxTokens(), row.getTopP());
        }
    }

    private record ConfiguredModel(OpenAiChatModel model, ModelSettings settings, String source)
    {
    }

    /**
     * 当前生效向量模型快照（model_type=embedding 的启用行；无启用行为 null）。
     * 向量模型不是 spring-ai 的 ChatModel，知识库侧的 EmbeddingClient 自己发 HTTP，所以这里只保存连接参数。
     *
     * @param baseUrl   已归一化的端点前缀（请求时再拼 /v1/embeddings）
     * @param dimensions 向量维度（请求时作为 dimensions 参数，入库时写进 kb_chunk.embedding_dim）
     * @param source    "DB#id:模型名"，用于日志与后台展示
     */
    public record EmbeddingSpec(String baseUrl, String apiKey, String modelCode, int dimensions, String source)
    {
        /** 向量签名：同模型同维度的向量才互相可比，换模型/维度后旧向量据此识别为过期 */
        public String signature()
        {
            return modelCode + ":" + dimensions;
        }
    }

    /** 当前生效向量模型（无启用行时为 null——知识库退化为纯关键词检索） */
    private volatile EmbeddingSpec embeddingCurrent;

    public AiModelManager(AiModelConfigMapper mapper)
    {
        this.mapper = mapper;
    }

    /**
     * 启动时加载：DB 异常不阻断应用启动（回退 Nacos 兜底）
     */
    @PostConstruct
    public void init()
    {
        try
        {
            refresh();
        }
        catch (Exception e)
        {
            log.error("[AiModel] 启动加载模型配置失败，使用 Nacos 兜底配置: {}", e.getMessage());
            current = configure(current, fallbackSettings(), FALLBACK_SOURCE);
        }
    }

    /**
     * 重新解析当前生效模型：配置有变化时构建客户端；无启用行时使用 Nacos 兜底；异常时保留旧值。
     * 30s 轮询与本方法共用，仅在实际发生变化时打印日志（避免定时刷屏）。
     */
    public synchronized void refresh()
    {
        try
        {
            AiModelConfig row = activeRow("chat");
            String previousSource = getCurrentSource();
            if (row == null)
            {
                current = configure(current, fallbackSettings(), FALLBACK_SOURCE);
                if (!FALLBACK_SOURCE.equals(previousSource))
                {
                    log.info("[AiModel] 无启用模型配置，回退 Nacos 兜底（{}）", fallbackModel);
                }
            }
            else
            {
                String newSource = "DB#" + row.getId() + ":" + row.getModelName();
                current = configure(current, new ModelSettings(row), newSource);
                if (!newSource.equals(previousSource))
                {
                    log.info("[AiModel] 当前生效模型切换为 {}（{} @ {}）", newSource, row.getModelCode(), row.getBaseUrl());
                }
            }
        }
        catch (Exception e)
        {
            log.error("[AiModel] 刷新模型配置失败，保留旧模型: {}", e.getMessage());
        }
        refreshVision();
        refreshEmbedding();
    }

    /**
     * 刷新向量模型：启用行 → 快照；无启用行 → 置空。维度缺失的脏行按未启用处理并告警（校验层本不该放行）。
     */
    private synchronized void refreshEmbedding()
    {
        try
        {
            AiModelConfig row = activeRow("embedding");
            if (row == null || row.getDimensions() == null || row.getDimensions() <= 0)
            {
                if (row != null)
                {
                    log.warn("[AiModel] 向量模型 id={} 未配置维度，按未启用处理", row.getId());
                }
                if (embeddingCurrent != null)
                {
                    log.info("[AiModel] 向量模型已停用（原 {}），知识库退化为纯关键词检索", embeddingCurrent.source());
                }
                embeddingCurrent = null;
                return;
            }
            EmbeddingSpec spec = new EmbeddingSpec(normalizeBaseUrl(row.getBaseUrl()), row.getApiKey(), row.getModelCode(),
                    row.getDimensions(), "DB#" + row.getId() + ":" + row.getModelName());
            EmbeddingSpec old = embeddingCurrent;
            embeddingCurrent = spec;
            if (old == null || !old.source().equals(spec.source()) || !old.signature().equals(spec.signature()))
            {
                log.info("[AiModel] 当前生效向量模型切换为 {}（{} {}维 @ {}）", spec.source(), spec.modelCode(), spec.dimensions(), spec.baseUrl());
            }
        }
        catch (Exception e)
        {
            log.error("[AiModel] 刷新向量模型配置失败，保留旧配置: {}", e.getMessage());
        }
    }

    /** 当前生效向量模型快照（未启用为 null） */
    public EmbeddingSpec getEmbedding()
    {
        return embeddingCurrent;
    }

    /**
     * 刷新视觉模型：配置有变化时构建客户端；无启用行时置空。
     * 构建失败保留旧值仅记日志，与文本模型语义一致。
     */
    private synchronized void refreshVision()
    {
        try
        {
            AiModelConfig row = activeRow("vision");
            if (row == null)
            {
                if (visionCurrent != null)
                {
                    log.info("[AiModel] 视觉模型已停用（原 {}）", visionCurrent.source());
                    visionCurrent = null;
                }
                return;
            }
            String previousSource = getVisionSource();
            String newSource = "DB#" + row.getId() + ":" + row.getModelName();
            visionCurrent = configure(visionCurrent, new ModelSettings(row), newSource);
            if (!newSource.equals(previousSource))
            {
                log.info("[AiModel] 当前生效视觉模型切换为 {}（{} @ {}）", newSource, row.getModelCode(), row.getBaseUrl());
            }
        }
        catch (Exception e)
        {
            log.error("[AiModel] 刷新视觉模型配置失败，保留旧模型: {}", e.getMessage());
        }
    }

    /**
     * 定时兜底：多实例部署下，其他实例的写操作本实例感知不到，靠轮询收敛（30s）
     */
    @Scheduled(fixedDelay = 30000)
    public void scheduledRefresh()
    {
        refresh();
    }

    /**
     * 获取当前生效模型（理论上不为 null；极端时序下惰性兜底）
     */
    public OpenAiChatModel getCurrent()
    {
        ConfiguredModel model = current;
        if (model == null)
        {
            synchronized (this)
            {
                if (current == null)
                {
                    current = configure(null, fallbackSettings(), FALLBACK_SOURCE);
                }
                model = current;
            }
        }
        return model.model();
    }

    public String getCurrentSource()
    {
        ConfiguredModel model = current;
        return model == null ? FALLBACK_SOURCE : model.source();
    }

    /** 当前生效模型标识（无兜底信息时为空串） */
    public String getActiveModelCode()
    {
        ConfiguredModel model = current;
        return model == null ? "" : model.settings().modelCode();
    }

    /**
     * 当前启用的文本对话模型配置行（无则 null）
     */
    public AiModelConfig activeRow()
    {
        return activeRow("chat");
    }

    /**
     * 按类型取当前启用的数据库配置行（无则 null）；存量行 model_type 由 DDL DEFAULT + 增量脚本归一为 chat
     */
    public AiModelConfig activeRow(String modelType)
    {
        return mapper.selectOne(new LambdaQueryWrapper<AiModelConfig>()
                .eq(AiModelConfig::getModelType, modelType)
                .eq(AiModelConfig::getStatus, "0")
                .eq(AiModelConfig::getDelFlag, "0")
                .last("limit 1"));
    }

    /**
     * 当前生效视觉模型（未启用为 null；调用方需先 hasVision() 判断）
     */
    public OpenAiChatModel getVision()
    {
        ConfiguredModel model = visionCurrent;
        return model == null ? null : model.model();
    }

    /** 是否已启用视觉模型 */
    public boolean hasVision()
    {
        return visionCurrent != null;
    }

    public String getVisionSource()
    {
        ConfiguredModel model = visionCurrent;
        return model == null ? "" : model.source();
    }

    /** 当前生效视觉模型标识（未启用为空串） */
    public String getVisionModelCode()
    {
        ConfiguredModel model = visionCurrent;
        return model == null ? "" : model.settings().modelCode();
    }

    private ModelSettings fallbackSettings()
    {
        return new ModelSettings(fallbackBaseUrl, fallbackApiKey, fallbackModel, fallbackTemperature,
                fallbackMaxTokens, fallbackTopP);
    }

    private ConfiguredModel configure(ConfiguredModel previous, ModelSettings settings, String source)
    {
        if (previous != null && previous.settings().equals(settings))
        {
            return previous.source().equals(source) ? previous : new ConfiguredModel(previous.model(), settings, source);
        }
        OpenAiChatModel model = build(settings.baseUrl(), settings.apiKey(), settings.modelCode(),
                settings.temperature(), settings.maxTokens(), settings.topP());
        return new ConfiguredModel(model, settings, source);
    }

    /**
     * 按配置构建 OpenAI 兼容 ChatModel（Kimi/百炼/自定义端点统一走此路径）
     */
    public OpenAiChatModel build(String baseUrl, String apiKey, String modelCode,
                                 Double temperature, Integer maxTokens, Double topP)
    {
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(normalizeBaseUrl(baseUrl))
                .apiKey(apiKey)
                .build();
        return OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(OpenAiChatOptions.builder()
                        .model(modelCode)
                        .temperature(temperature == null ? 1.0 : temperature)
                        .maxTokens(maxTokens == null ? 8192 : maxTokens)
                        .topP(topP)
                        // 流式模式下让网关在最后一个 chunk 返回 usage（否则 token_usage 恒为 0）
                        .streamUsage(true)
                        .build())
                .build();
    }

    /**
     * 归一化 OpenAI 兼容端点前缀：spring-ai 会在 baseUrl 后原样拼 /v1/chat/completions
     * （无任何去重逻辑），此处剥掉结尾多余的斜杠、/chat/completions、/v1，
     * 使 https://host、https://host/v1、https://host/v1/chat/completions 三种填法等价，
     * 避免拼出 /v1/v1/chat/completions 导致 404。
     */
    public static String normalizeBaseUrl(String baseUrl)
    {
        String url = baseUrl == null ? "" : baseUrl.trim();
        while (url.endsWith("/"))
        {
            url = url.substring(0, url.length() - 1);
        }
        if (url.endsWith("/chat/completions"))
        {
            url = url.substring(0, url.length() - "/chat/completions".length());
        }
        if (url.endsWith("/v1"))
        {
            url = url.substring(0, url.length() - "/v1".length());
        }
        return url;
    }
}
