package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.mapper.AiModelConfigMapper;
import com.lxq.common.core.config.ExternalApiConfigProvider;
import com.lxq.common.core.exception.ServiceException;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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
 * <p>
 * 两个按模型生效的开关：「出站代理」（请求经站点代理 AI_MODEL_PROXY_URL 发出，供境内服务器访问 OpenAI 等直连不通的端点）
 * 与「推理模型」（OpenAI o 系列 / GPT-5 及后续的参数写法）。两者都不开时行为与此前完全一致。
 *
 * @author lxq
 */
@Service
public class AiModelManager implements ExternalApiConfigProvider
{
    private static final Logger log = LoggerFactory.getLogger(AiModelManager.class);
    private static final String FALLBACK_SOURCE = "NACOS兜底";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> EXTENSION_TYPES = Set.of(
            "search", "weather", "image", "video", "voice", "transcribe", "video_vision");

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

    /** 站点模型出站代理（如 http://lxq-google-proxy:7890），留空=直连；仅 http://主机:端口，不含凭据、路径或订阅链接 */
    @Value("${ai.model.proxy-url:}")
    private String proxyUrl;

    /** 经代理发出的 JDK HttpClient（对话/视觉的流式与非流式、向量共用）；站点未配置代理时为 null。代理属启动期配置，不随模型热切换 */
    private volatile HttpClient proxyHttpClient;

    /** 切换时原子替换生效配置，进行中的请求继续用旧模型收尾。 */
    private volatile ConfiguredModel current;
    private volatile ConfiguredModel visionCurrent;

    private record ModelSettings(String baseUrl, String apiKey, String modelCode,
                                 Double temperature, Integer maxTokens, Double topP, boolean useProxy, boolean reasoning)
    {
        private ModelSettings(AiModelConfig row)
        {
            this(row.getBaseUrl(), row.getApiKey(), row.getModelCode(), row.getTemperature(),
                    row.getMaxTokens(), row.getTopP(), Boolean.TRUE.equals(row.getUseProxy()),
                    Boolean.TRUE.equals(row.getIsReasoning()));
        }
    }

    private record ConfiguredModel(ChatModel model, ModelSettings settings, String source, BotChatModel bot) { }

    private boolean chatRefreshFailed;
    private String chatProvider = "";

    /** AI 问答沿用对话模型的配置和回退策略，工具兼容逻辑与群机器人一致。 */
    public synchronized BotChatModel assistantChat()
    {
        getCurrent();
        return current.bot();
    }

    public synchronized BotChatModel botChat()
    {
        if (chatRefreshFailed || current == null || FALLBACK_SOURCE.equals(current.source()))
        {
            throw new ServiceException("请先在模型配置中启用有效的对话模型");
        }
        return current.bot();
    }

    public synchronized Map<String, Object> botStatus()
    {
        if (chatRefreshFailed) return Map.of("error", "模型刷新失败，机器人已暂停调用，请检查配置");
        if (current == null || FALLBACK_SOURCE.equals(current.source()))
            return Map.of("error", "请启用对话模型，机器人不会自动使用其他服务商");
        return Map.of("source", current.source(), "model", current.settings().modelCode(),
                "provider", chatProvider, "proxy", current.settings().useProxy(),
                "reasoning", current.settings().reasoning(), "mode", current.bot().mode());
    }

    /**
     * 当前生效向量模型快照（model_type=embedding 的启用行；无启用行为 null）。
     * 向量模型不是 spring-ai 的 ChatModel，知识库侧的 EmbeddingClient 自己发 HTTP，所以这里只保存连接参数。
     *
     * @param baseUrl   已归一化的端点前缀（请求时再拼 /v1/embeddings）
     * @param dimensions 向量维度（请求时作为 dimensions 参数，入库时写进 kb_chunk.embedding_dim）
     * @param source    "DB#id:模型名"，用于日志与后台展示
     * @param useProxy  是否经站点出站代理发出（{@link #proxyHttpClient()}）
     */
    public record EmbeddingSpec(String baseUrl, String apiKey, String modelCode, int dimensions, String source,
                                boolean useProxy)
    {
        /** 向量签名：同模型同维度的向量才互相可比，换模型/维度后旧向量据此识别为过期 */
        public String signature()
        {
            return modelCode + ":" + dimensions;
        }
    }

    /** 当前生效向量模型（无启用行时为 null——知识库退化为纯关键词检索） */
    private volatile EmbeddingSpec embeddingCurrent;

    /** 系统内置编码 -> 快照（含启停态，用于区分显式停用与未落库） */
    private volatile Map<String, ApiSpec> builtinSnapshots = Collections.emptyMap();

    /** 扩展类型（image/video/voice/transcribe/video_vision 等）-> 当前启用快照 */
    private volatile Map<String, ApiSpec> activeTypeSnapshots = Collections.emptyMap();

    /** 数据库中存在配置行的扩展类型集合 */
    private volatile Set<String> presentExtensionTypes = Collections.emptySet();

    private final AiUsageRecorder recorder;

    public AiModelManager(AiModelConfigMapper mapper, AiUsageRecorder recorder)
    {
        this.mapper = mapper;
        this.recorder = recorder;
    }

    /**
     * 启动时加载：先解析出站代理（配置非法直接阻止启动，避免带着错误代理静默直连）；
     * DB 异常不阻断应用启动（回退 Nacos 兜底）
     */
    @PostConstruct
    public void init()
    {
        proxyHttpClient = buildProxyClient(proxyUrl);
        if (proxyHttpClient != null)
        {
            log.info("[AiModel] 模型出站代理已配置：{}", getProxyUrl());
        }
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
            chatProvider = row == null || row.getProvider() == null ? "" : row.getProvider();
            chatRefreshFailed = false;
        }
        catch (Exception e)
        {
            chatRefreshFailed = true;
            log.error("[AiModel] 刷新模型配置失败，保留旧模型: {}", e.getMessage());
        }
        refreshVision();
        refreshEmbedding();
        refreshExtensions();
    }

    /** 刷新系统内置外部 API 与多模态扩展模型缓存 */
    private synchronized void refreshExtensions()
    {
        try
        {
            List<AiModelConfig> rows = mapper.selectList(new LambdaQueryWrapper<AiModelConfig>()
                    .eq(AiModelConfig::getDelFlag, "0")
                    .in(AiModelConfig::getModelType, EXTENSION_TYPES)
                    .orderByDesc(AiModelConfig::getId));
            if (rows == null)
            {
                return;
            }
            Map<String, ApiSpec> byBuiltin = new HashMap<>();
            Map<String, ApiSpec> activeByType = new HashMap<>();
            Set<String> present = new HashSet<>();
            for (AiModelConfig row : rows)
            {
                if (row == null)
                {
                    continue;
                }
                String type = row.getModelType() == null ? "" : row.getModelType().trim();
                if (!type.isEmpty())
                {
                    present.add(type);
                }
                ApiSpec spec = toApiSpec(row);
                if (spec.builtinCode() != null && !spec.builtinCode().isBlank())
                {
                    byBuiltin.putIfAbsent(spec.builtinCode(), spec);
                }
                if (spec.enabled() && !type.isEmpty())
                {
                    activeByType.putIfAbsent(type, spec);
                }
            }
            builtinSnapshots = Collections.unmodifiableMap(byBuiltin);
            activeTypeSnapshots = Collections.unmodifiableMap(activeByType);
            presentExtensionTypes = Collections.unmodifiableSet(present);
        }
        catch (Exception e)
        {
            log.warn("[AiModel] 刷新扩展 API 配置失败（若尚未执行 V098 迁移属正常）: {}", e.getMessage());
        }
    }

    @Override
    public Optional<ApiSpec> byBuiltinCode(String builtinCode)
    {
        if (builtinCode == null || builtinCode.isBlank())
        {
            return Optional.empty();
        }
        return Optional.ofNullable(builtinSnapshots.get(builtinCode.trim()));
    }

    @Override
    public Optional<ApiSpec> activeByType(String modelType)
    {
        if (modelType == null || modelType.isBlank())
        {
            return Optional.empty();
        }
        return Optional.ofNullable(activeTypeSnapshots.get(modelType.trim()));
    }

    @Override
    public boolean hasAnyByType(String modelType)
    {
        return modelType != null && presentExtensionTypes.contains(modelType.trim());
    }

    public static Map<String, String> parseExtraConfig(String raw)
    {
        if (raw == null || raw.isBlank())
        {
            return Collections.emptyMap();
        }
        try
        {
            Map<String, Object> parsed = JSON.readValue(raw, new TypeReference<>() {});
            if (parsed == null || parsed.isEmpty())
            {
                return Collections.emptyMap();
            }
            Map<String, String> out = new HashMap<>();
            for (Map.Entry<String, Object> e : parsed.entrySet())
            {
                if (e.getKey() != null && e.getValue() != null)
                {
                    out.put(e.getKey(), String.valueOf(e.getValue()).trim());
                }
            }
            return Collections.unmodifiableMap(out);
        }
        catch (Exception ignored)
        {
            return Collections.emptyMap();
        }
    }

    private static ApiSpec toApiSpec(AiModelConfig row)
    {
        return new ApiSpec(
                row.getBuiltinCode() == null ? "" : row.getBuiltinCode().trim(),
                row.getModelType() == null ? "" : row.getModelType().trim(),
                row.getModelName() == null ? "" : row.getModelName().trim(),
                row.getProvider() == null ? "" : row.getProvider().trim(),
                row.getBaseUrl() == null ? "" : row.getBaseUrl().trim(),
                row.getApiKey() == null ? "" : row.getApiKey().trim(),
                row.getModelCode() == null ? "" : row.getModelCode().trim(),
                parseExtraConfig(row.getExtraConfig()),
                "0".equals(row.getStatus()));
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
                    row.getDimensions(), "DB#" + row.getId() + ":" + row.getModelName(),
                    Boolean.TRUE.equals(row.getUseProxy()));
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
    public ChatModel getCurrent()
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
    public ChatModel getVision()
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

    /** 站点是否配置了模型出站代理（未配置时后台不可打开「出站代理」开关） */
    public boolean isProxyConfigured()
    {
        return proxyHttpClient != null;
    }

    /** 站点模型出站代理地址（后台展示用，如 http://lxq-google-proxy:7890）；未配置为空串 */
    public String getProxyUrl()
    {
        return proxyUrl == null ? "" : proxyUrl.strip();
    }

    /** 经代理发出的 JDK HttpClient（供 EmbeddingClient 复用）；站点未配置代理时为 null */
    public HttpClient proxyHttpClient()
    {
        return proxyHttpClient;
    }

    /**
     * 解析站点模型出站代理：校验规则与 Google 登录代理一致，只接受 http://主机:端口。
     * 留空返回 null（全部直连）；不合法抛 {@link IllegalArgumentException} 阻止启动。
     */
    static HttpClient buildProxyClient(String value)
    {
        if (value == null || value.isBlank())
        {
            return null;
        }
        try
        {
            URI uri = URI.create(value.strip());
            if ("http".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getPort() > 0 && uri.getPort() <= 65535 && uri.getRawUserInfo() == null
                    && uri.getRawQuery() == null && uri.getRawFragment() == null
                    && (uri.getRawPath().isEmpty() || "/".equals(uri.getRawPath())))
            {
                return HttpClient.newBuilder()
                        .proxy(ProxySelector.of(InetSocketAddress.createUnresolved(uri.getHost(), uri.getPort())))
                        .build();
            }
        }
        catch (IllegalArgumentException ignored)
        {
            // 不将可能包含凭据的原始地址写入启动日志。
        }
        throw new IllegalArgumentException("ai.model.proxy-url 必须是 http://主机:端口");
    }

    private ModelSettings fallbackSettings()
    {
        return new ModelSettings(fallbackBaseUrl, fallbackApiKey, fallbackModel, fallbackTemperature,
                fallbackMaxTokens, fallbackTopP, false, false);
    }

    private ConfiguredModel configure(ConfiguredModel previous, ModelSettings settings, String source)
    {
        if (previous != null && previous.settings().equals(settings))
        {
            return previous.source().equals(source) ? previous : new ConfiguredModel(previous.model(), settings, source, previous.bot());
        }
        ChatModel model = build(settings.baseUrl(), settings.apiKey(), settings.modelCode(),
                settings.temperature(), settings.maxTokens(), settings.topP(), settings.useProxy(), settings.reasoning());
        String base = normalizeBaseUrl(settings.baseUrl());
        ResponsesToolClient responses = null;
        if ("https://api.openai.com".equalsIgnoreCase(base))
        {
            HttpClient http = settings.useProxy() ? proxyHttpClient
                    : HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(10)).build();
            responses = new ResponsesToolClient(http, base, settings.apiKey(), settings.modelCode(), settings.maxTokens(), recorder);
        }
        return new ConfiguredModel(model, settings, source, new BotChatModel(model, settings.modelCode(), responses));
    }

    /**
     * 按配置构建 OpenAI 兼容 ChatModel（Kimi/百炼/自定义端点统一走此路径）
     *
     * @param useProxy  是否经站点出站代理发出（流式与非流式都走）；站点未配置代理时抛 IllegalStateException
     * @param reasoning 是否按 OpenAI 推理模型发送参数：max_tokens 改为 max_completion_tokens，不带温度与 top_p
     */
    public ChatModel build(String baseUrl, String apiKey, String modelCode,
                                 Double temperature, Integer maxTokens, Double topP, boolean useProxy, boolean reasoning)
    {
        OpenAiApi.Builder builder = OpenAiApi.builder()
                .baseUrl(normalizeBaseUrl(baseUrl))
                .apiKey(apiKey);
        if (useProxy)
        {
            HttpClient proxy = proxyHttpClient;
            if (proxy == null)
            {
                throw new IllegalStateException("站点未配置模型出站代理（AI_MODEL_PROXY_URL）");
            }
            // 流式（WebClient）与非流式（RestClient）各自内置 HTTP 客户端，分别注入同一个带代理的 JDK HttpClient
            builder.restClientBuilder(RestClient.builder().requestFactory(new JdkClientHttpRequestFactory(proxy)))
                    .webClientBuilder(WebClient.builder().clientConnector(new JdkClientHttpConnector(proxy)));
        }
        int tokenLimit = maxTokens == null ? 8192 : maxTokens;
        OpenAiChatOptions.Builder options = OpenAiChatOptions.builder()
                .model(modelCode)
                // 流式模式下让网关在最后一个 chunk 返回 usage（否则 token_usage 恒为 0）
                .streamUsage(true);
        if (reasoning)
        {
            // OpenAI 推理模型（o 系列 / GPT-5 及后续）不认 max_tokens，温度与 top_p 只接受默认值——带上即 400
            options.maxCompletionTokens(tokenLimit);
        }
        else
        {
            options.temperature(temperature == null ? 1.0 : temperature)
                    .maxTokens(tokenLimit)
                    .topP(topP);
        }
        var delegate = OpenAiChatModel.builder()
                .openAiApi(builder.build())
                .defaultOptions(options.build())
                .build();
        return recorder.wrap(delegate, baseUrl, modelCode);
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
