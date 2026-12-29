package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.knowledge.service.EmbeddingClient;
import com.lxq.cloud.module.ai.mapper.AiModelConfigMapper;
import com.lxq.common.core.config.ExternalApiConfigProvider;
import com.lxq.common.core.config.ExternalApiTester;
import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * AI 模型与外部 API 统一配置服务：
 * <ul>
 *   <li>核心模型：chat（文本对话）/ vision（视觉多模态）/ embedding（向量），同类型互斥启用；</li>
 *   <li>多模态媒体：image（生图）/ video（生视频）/ voice（语音合成）/ transcribe（语音转文字）/ video_vision（视频理解），同类型互斥启用；</li>
 *   <li>系统固定 API：search（Tavily / DeepSeek Search，不互斥可并存）/ weather（和风天气），系统内置不可删除，固定端点项仅改密钥与备注。</li>
 * </ul>
 * API Key 对外脱敏，编辑回传掩码值时不覆盖库存密钥；内置项在库存密钥为空时自动兼容继承原站点集成配置与环境变量。
 * 文本/视觉/向量模型可按行打开「出站代理」，文本/视觉可按行打开「推理模型」，保存后热生效。
 *
 * @author lxq
 */
@Service
public class AiModelConfigService
{
    private static final Logger log = LoggerFactory.getLogger(AiModelConfigService.class);

    public static final String CLEAR_KEY_SENTINEL = "__CLEAR__";

    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final ObjectMapper JSON = new ObjectMapper();

    /** 服务商白名单 */
    private static final Set<String> PROVIDERS = Set.of("kimi", "dashscope", "deepseek", "tavily", "qweather", "custom");

    /** 全部模型与接口类型白名单 */
    private static final Set<String> MODEL_TYPES = Set.of(
            "chat", "vision", "embedding",
            "search", "weather",
            "image", "video", "voice", "transcribe", "video_vision");

    /** 多模态媒体扩展类型 */
    private static final Set<String> MEDIA_TYPES = Set.of("image", "video", "voice", "transcribe", "video_vision");

    /** 允许并发启用、不互斥的类型（联网搜索主/兜底可同时启用） */
    private static final Set<String> NON_EXCLUSIVE_TYPES = Set.of("search", "weather");

    /** 仅允许通过系统内置项维护、禁止手工新增的类型 */
    private static final Set<String> BUILTIN_ONLY_TYPES = Set.of("search", "weather");

    /** 端点、名称、标识完全由系统定死的内置编码（编辑时仅允许修改密钥与备注） */
    private static final Set<String> FIXED_ENDPOINT_BUILTINS = Set.of(
            ExternalApiConfigProvider.BUILTIN_TAVILY_SEARCH,
            ExternalApiConfigProvider.BUILTIN_DEEPSEEK_SEARCH);

    /** 向量维度的合理范围（百炼 v4 支持 64~2048，OpenAI 3-large 最高 3072） */
    private static final int MIN_DIMENSIONS = 64;
    private static final int MAX_DIMENSIONS = 4096;
    private static final int DEFAULT_DIMENSIONS = 512;

    /** 支持「出站代理」开关的类型（客户端统一由 AiModelManager / EmbeddingClient 构建，其余类型各自直连） */
    private static final Set<String> PROXY_TYPES = Set.of("chat", "vision", "embedding");

    /** 支持「推理模型」开关的类型（请求会带温度 / top_p / max_tokens 的对话类模型） */
    private static final Set<String> REASONING_TYPES = Set.of("chat", "vision");

    /** 「测试连接」超时秒数：推理模型先想再答，经代理的链路更慢，两者任一命中即放宽 */
    private static final long TEST_TIMEOUT_SECONDS = 15;
    private static final long SLOW_TEST_TIMEOUT_SECONDS = 60;

    private final AiModelConfigMapper mapper;
    private final AiModelManager modelManager;
    private final EmbeddingClient embeddingClient;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    @Autowired(required = false)
    private SiteIntegrationConfigProvider integrationConfig;

    @Autowired(required = false)
    private Environment env;

    @Autowired(required = false)
    private ExternalApiTester externalApiTester;

    @Autowired
    public AiModelConfigService(AiModelConfigMapper mapper, AiModelManager modelManager, EmbeddingClient embeddingClient)
    {
        this.mapper = mapper;
        this.modelManager = modelManager;
        this.embeddingClient = embeddingClient;
    }

    public Page<AiModelConfig> page(int pageNum, int pageSize, String modelName, String provider, String status, String modelType)
    {
        Page<AiModelConfig> result = mapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<AiModelConfig>()
                        .eq(AiModelConfig::getDelFlag, "0")
                        .like(notBlank(modelName), AiModelConfig::getModelName, modelName)
                        .eq(notBlank(provider), AiModelConfig::getProvider, provider)
                        .eq(notBlank(status), AiModelConfig::getStatus, status)
                        .eq(notBlank(modelType), AiModelConfig::getModelType, modelType)
                        .orderByAsc(AiModelConfig::getIsBuiltin)
                        .orderByDesc(AiModelConfig::getId));
        result.getRecords().forEach(this::enrichAndMask);
        return result;
    }

    public AiModelConfig getById(Long id)
    {
        AiModelConfig entity = mapper.selectById(id);
        if (entity != null)
        {
            enrichAndMask(entity);
        }
        return entity;
    }

    /**
     * 当前生效信息（前端顶部横幅）：文本/视觉/向量模型 + 外部 API 与多模态扩展就绪摘要
     */
    public Map<String, Object> current()
    {
        Map<String, Object> info = new HashMap<>();
        info.put("modelProxyConfigured", modelManager.isProxyConfigured());
        info.put("modelProxyUrl", modelManager.getProxyUrl());
        AiModelConfig row = modelManager.activeRow();
        if (row != null)
        {
            enrichAndMask(row);
            info.put("model", row);
        }
        info.put("source", modelManager.getCurrentSource());
        info.put("bot", modelManager.botStatus());
        AiModelConfig visionRow = modelManager.activeRow("vision");
        if (visionRow != null)
        {
            enrichAndMask(visionRow);
            info.put("visionModel", visionRow);
        }
        info.put("visionSource", modelManager.getVisionSource());
        AiModelConfig embeddingRow = modelManager.activeRow("embedding");
        if (embeddingRow != null)
        {
            enrichAndMask(embeddingRow);
            info.put("embeddingModel", embeddingRow);
        }
        info.put("extensions", buildExtensionSummary());
        return info;
    }

    public void add(AiModelConfig entity)
    {
        entity.setIsBuiltin(false);
        entity.setBuiltinCode(null);
        if (!notBlank(entity.getModelType()))
        {
            entity.setModelType("chat");
        }
        if (BUILTIN_ONLY_TYPES.contains(entity.getModelType()))
        {
            throw new ServiceException("联网搜索与和风天气为系统内置固定配置，请直接在列表中修改对应项密钥");
        }
        validateCustom(entity, true);
        entity.setStatus("1");
        entity.setDelFlag("0");
        normalizeByType(entity);
        mapper.insert(entity);
    }

    public void update(AiModelConfig entity)
    {
        AiModelConfig existing = entity.getId() == null ? null : mapper.selectById(entity.getId());
        if (existing == null || "2".equals(existing.getDelFlag()))
        {
            throw new ServiceException("模型配置不存在");
        }
        if (Boolean.TRUE.equals(existing.getIsBuiltin()))
        {
            updateBuiltin(existing, entity);
            return;
        }
        if (BUILTIN_ONLY_TYPES.contains(entity.getModelType()))
        {
            throw new ServiceException("不可将普通模型修改为系统内置接口类型");
        }
        validateCustom(entity, false);
        normalizeByType(entity);
        LambdaUpdateWrapper<AiModelConfig> wrapper = new LambdaUpdateWrapper<AiModelConfig>()
                .eq(AiModelConfig::getId, entity.getId())
                .set(AiModelConfig::getModelName, entity.getModelName().trim())
                .set(AiModelConfig::getProvider, entity.getProvider())
                .set(AiModelConfig::getBaseUrl, entity.getBaseUrl().trim())
                .set(AiModelConfig::getModelCode, entity.getModelCode().trim())
                .set(AiModelConfig::getModelType, notBlank(entity.getModelType()) ? entity.getModelType() : "chat")
                .set(AiModelConfig::getTemperature, entity.getTemperature())
                .set(AiModelConfig::getMaxTokens, entity.getMaxTokens())
                .set(AiModelConfig::getTopP, entity.getTopP())
                .set(AiModelConfig::getDimensions, entity.getDimensions())
                .set(AiModelConfig::getUseProxy, Boolean.TRUE.equals(entity.getUseProxy()))
                .set(AiModelConfig::getIsReasoning, Boolean.TRUE.equals(entity.getIsReasoning()))
                .set(AiModelConfig::getExtraConfig, sanitizeExtraConfig(entity.getModelType(), entity.getExtraConfig()))
                .set(AiModelConfig::getRemark, entity.getRemark());
        if (notBlank(entity.getApiKey()) && !isMasked(entity.getApiKey()))
        {
            wrapper.set(AiModelConfig::getApiKey, entity.getApiKey().trim());
        }
        mapper.update(null, wrapper);
        AiModelConfig reloaded = mapper.selectById(entity.getId());
        if (reloaded != null && "0".equals(reloaded.getStatus()))
        {
            modelManager.refresh();
        }
    }

    /**
     * 更新系统内置配置：
     * <ul>
     *   <li>固定端点项（tavily_search / deepseek_search）：锁定名称/服务商/类型/端点/模型标识，只允许改密钥与备注；</li>
     *   <li>和风天气（qweather）：锁定服务商/类型/标识，允许改专属 Host、Ed25519 私钥、Kid/Sub 与备注；</li>
     *   <li>内置多模态槽位（media_*）：锁定类型与内置身份，允许改名称/服务商/接口地址/密钥/模型标识/音色与备注。</li>
     * </ul>
     */
    private void updateBuiltin(AiModelConfig existing, AiModelConfig input)
    {
        String code = existing.getBuiltinCode() == null ? "" : existing.getBuiltinCode().trim();
        LambdaUpdateWrapper<AiModelConfig> wrapper = new LambdaUpdateWrapper<AiModelConfig>()
                .eq(AiModelConfig::getId, existing.getId())
                .set(AiModelConfig::getRemark, input.getRemark());

        if (FIXED_ENDPOINT_BUILTINS.contains(code))
        {
            // 系统定死的外部 API：仅允许修改密钥与备注
            applyBuiltinApiKeyUpdate(wrapper, input.getApiKey());
        }
        else if (ExternalApiConfigProvider.BUILTIN_QWEATHER.equals(code))
        {
            String host = input.getBaseUrl() == null ? "" : input.getBaseUrl().trim();
            if (!host.isEmpty())
            {
                validateExternalHttpsUrl("和风天气 API Host", host);
                host = host.replaceAll("/+$", "");
            }
            String extra = sanitizeQWeatherExtra(input.getExtraConfig());
            wrapper.set(AiModelConfig::getBaseUrl, host)
                    .set(AiModelConfig::getExtraConfig, extra);
            applyBuiltinApiKeyUpdate(wrapper, input.getApiKey());
        }
        else
        {
            String name = notBlank(input.getModelName()) ? input.getModelName().trim() : existing.getModelName();
            String provider = notBlank(input.getProvider()) && PROVIDERS.contains(input.getProvider())
                    ? input.getProvider() : existing.getProvider();
            String baseUrl = input.getBaseUrl() == null ? "" : input.getBaseUrl().trim();
            if (!baseUrl.isEmpty())
            {
                validateExternalHttpsUrl("接口地址", baseUrl);
                baseUrl = normalizeMediaBaseUrl(baseUrl);
            }
            String modelCode = input.getModelCode() == null ? "" : input.getModelCode().trim();
            String extra = sanitizeExtraConfig(existing.getModelType(), input.getExtraConfig());
            wrapper.set(AiModelConfig::getModelName, name)
                    .set(AiModelConfig::getProvider, provider)
                    .set(AiModelConfig::getBaseUrl, baseUrl)
                    .set(AiModelConfig::getModelCode, modelCode)
                    .set(AiModelConfig::getExtraConfig, extra);
            applyBuiltinApiKeyUpdate(wrapper, input.getApiKey());
        }

        mapper.update(null, wrapper);
        modelManager.refresh();
    }

    private void applyBuiltinApiKeyUpdate(LambdaUpdateWrapper<AiModelConfig> wrapper, String rawKey)
    {
        if (CLEAR_KEY_SENTINEL.equals(rawKey))
        {
            wrapper.set(AiModelConfig::getApiKey, "");
            return;
        }
        if (notBlank(rawKey) && !isMasked(rawKey))
        {
            wrapper.set(AiModelConfig::getApiKey, rawKey.trim());
        }
    }

    /**
     * 启停逻辑：chat/vision/embedding/media 同类型互斥启用；search/weather 允许并存不互斥
     */
    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public void enable(Long id)
    {
        AiModelConfig row = mapper.selectById(id);
        if (row == null || "2".equals(row.getDelFlag()))
        {
            throw new ServiceException("模型配置不存在");
        }
        String modelType = notBlank(row.getModelType()) ? row.getModelType() : "chat";
        if (!NON_EXCLUSIVE_TYPES.contains(modelType))
        {
            mapper.update(null, new LambdaUpdateWrapper<AiModelConfig>()
                    .eq(AiModelConfig::getModelType, modelType)
                    .eq(AiModelConfig::getStatus, "0")
                    .set(AiModelConfig::getStatus, "1"));
        }
        mapper.update(null, new LambdaUpdateWrapper<AiModelConfig>()
                .eq(AiModelConfig::getId, id)
                .set(AiModelConfig::getStatus, "0"));
        if (TransactionSynchronizationManager.isSynchronizationActive())
        {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization()
            {
                @Override public void afterCommit() { modelManager.refresh(); }
            });
        }
        else modelManager.refresh();
        log.info("[AiModel] 启用配置 id={}（{}，类型 {}）", id, row.getModelName(), modelType);
    }

    /**
     * 停用配置
     */
    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public void disable(Long id)
    {
        AiModelConfig row = mapper.selectById(id);
        if (row == null || "2".equals(row.getDelFlag()))
        {
            throw new ServiceException("模型配置不存在");
        }
        mapper.update(null, new LambdaUpdateWrapper<AiModelConfig>()
                .eq(AiModelConfig::getId, id)
                .set(AiModelConfig::getStatus, "1"));
        modelManager.refresh();
        log.info("[AiModel] 停用配置 id={}（{}，类型 {}）", id, row.getModelName(), row.getModelType());
    }

    public void delete(Long id)
    {
        AiModelConfig existing = id == null ? null : mapper.selectById(id);
        if (existing != null && Boolean.TRUE.equals(existing.getIsBuiltin()))
        {
            throw new ServiceException("系统内置配置【" + existing.getModelName() + "】不允许删除，仅支持修改密钥或停用");
        }
        mapper.deleteById(id);
        modelManager.refresh();
    }

    /**
     * 测试连接：按给定配置（或已有配置 + 兼容继承凭据）真实调用一次，返回耗时与摘要。
     */
    public Map<String, Object> test(AiModelConfig input)
    {
        AiModelConfig stored = input.getId() != null ? mapper.selectById(input.getId()) : null;
        if (stored != null)
        {
            if (Boolean.TRUE.equals(stored.getIsBuiltin()))
            {
                input.setIsBuiltin(true);
                input.setBuiltinCode(stored.getBuiltinCode());
                input.setModelType(stored.getModelType());
                input.setProvider(stored.getProvider());
                if (FIXED_ENDPOINT_BUILTINS.contains(stored.getBuiltinCode()))
                {
                    input.setBaseUrl(stored.getBaseUrl());
                    input.setModelCode(stored.getModelCode());
                }
            }
            if (!notBlank(input.getApiKey()) || isMasked(input.getApiKey()))
            {
                input.setApiKey(stored.getApiKey());
            }
        }
        String type = notBlank(input.getModelType()) ? input.getModelType() : "chat";
        if ("search".equals(type))
        {
            return testSearch(input);
        }
        if ("weather".equals(type))
        {
            return testWeather(input);
        }
        if (MEDIA_TYPES.contains(type))
        {
            return testMedia(input);
        }
        validateCustom(input, false);
        if ("embedding".equals(type))
        {
            return testEmbedding(input);
        }
        boolean reasoning = Boolean.TRUE.equals(input.getIsReasoning());
        OpenAiChatModel model = modelManager.build(input.getBaseUrl().trim(), input.getApiKey().trim(),
                input.getModelCode().trim(), input.getTemperature(), input.getMaxTokens(), input.getTopP(),
                Boolean.TRUE.equals(input.getUseProxy()), reasoning);
        long start = System.currentTimeMillis();
        try
        {
            long timeoutSeconds = reasoning || Boolean.TRUE.equals(input.getUseProxy())
                    ? SLOW_TEST_TIMEOUT_SECONDS : TEST_TIMEOUT_SECONDS;
            ChatResponse response = CompletableFuture.supplyAsync(() ->
                            model.call(new Prompt("请只回复两个字：连接成功")))
                    .get(timeoutSeconds, TimeUnit.SECONDS);
            long cost = System.currentTimeMillis() - start;
            String reply = response.getResult() != null && response.getResult().getOutput() != null
                    ? response.getResult().getOutput().getText() : "";
            Map<String, Object> result = new HashMap<>();
            result.put("latencyMs", cost);
            result.put("reply", reply == null ? "" : reply.trim());
            log.info("[AiModel] 测试连接成功 model={} latency={}ms", input.getModelCode(), cost);
            return result;
        }
        catch (Exception e)
        {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            String message = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
            log.warn("[AiModel] 测试连接失败 model={}: {}", input.getModelCode(), message);
            if (message.contains("404"))
            {
                message += "（接口地址可能不正确，请核对服务商的 OpenAI 兼容端点前缀，无需以 /v1 结尾）";
            }
            // OpenAI 推理模型拒绝 max_tokens / 非默认采样参数时的固定报错文案，提示管理员改参数模式而不是排查网络
            if (!reasoning && (message.contains("max_completion_tokens") || message.contains("Only the default")))
            {
                message += "（该模型可能是 OpenAI 推理模型，请打开「推理模型」开关后重试）";
            }
            throw new ServiceException("连接失败：" + message);
        }
    }

    private Map<String, Object> testSearch(AiModelConfig input)
    {
        String code = input.getBuiltinCode() == null ? "" : input.getBuiltinCode().trim();
        String apiKey = resolveEffectiveKey(input);
        boolean isDeepSeek = ExternalApiConfigProvider.BUILTIN_DEEPSEEK_SEARCH.equals(code) || "deepseek".equals(input.getProvider());
        if (!notBlank(apiKey) && isDeepSeek)
        {
            // DeepSeek Search 支持留空复用当前启用的 DeepSeek 对话/视觉模型密钥
            for (String type : List.of("chat", "vision"))
            {
                AiModelConfig row = modelManager.activeRow(type);
                if (row != null && isDeepSeekHost(row.getBaseUrl()) && notBlank(row.getApiKey()))
                {
                    apiKey = row.getApiKey().trim();
                    break;
                }
            }
        }
        if (!notBlank(apiKey))
        {
            throw new ServiceException("尚未配置 API Key，请先填写密钥后再测试连接");
        }
        String url = isDeepSeek ? "https://api.deepseek.com/v1/tools/search" : "https://api.tavily.com/search";
        Map<String, Object> payload = isDeepSeek
                ? Map.of("query", "今日天气", "count", 1, "need_content", false)
                : Map.of("topic", "general", "query", "hello", "max_results", 1);
        long start = System.currentTimeMillis();
        try
        {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(payload)))
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            long cost = System.currentTimeMillis() - start;
            if (resp.statusCode() / 100 != 2)
            {
                throw new ServiceException("搜索接口返回 HTTP " + resp.statusCode() + "，请核对密钥及额度");
            }
            int count = JSON.readTree(resp.body()).path("results").size();
            return Map.of("latencyMs", cost, "reply", "搜索服务正常，返回 " + count + " 条结果");
        }
        catch (ServiceException ex)
        {
            throw ex;
        }
        catch (Exception ex)
        {
            throw new ServiceException("联网搜索连接失败：" + ex.getMessage());
        }
    }

    private Map<String, Object> testWeather(AiModelConfig input)
    {
        if (externalApiTester == null)
        {
            throw new ServiceException("当前运行环境未挂载和风天气测试器");
        }
        String host = notBlank(input.getBaseUrl()) ? input.getBaseUrl().trim() : fallbackValue(SiteIntegrationKeys.WEATHER_HF_HOST, "weather.hf.host");
        String privateKey = resolveEffectiveKey(input);
        Map<String, String> extra = AiModelManager.parseExtraConfig(input.getExtraConfig());
        String kid = notBlank(extra.get("kid")) ? extra.get("kid") : fallbackValue(SiteIntegrationKeys.WEATHER_HF_KID, "weather.hf.kid");
        String sub = notBlank(extra.get("sub")) ? extra.get("sub") : fallbackValue(SiteIntegrationKeys.WEATHER_HF_SUB, "weather.hf.sub");
        if (!notBlank(host) || !notBlank(privateKey) || !notBlank(kid) || !notBlank(sub))
        {
            throw new ServiceException("请先完整配置和风天气的专属 API Host、Kid、Sub 与 Ed25519 私钥");
        }
        validateExternalHttpsUrl("和风天气 API Host", host);
        long start = System.currentTimeMillis();
        Map<String, Object> data = externalApiTester.testQWeather(host.replaceAll("/+$", ""), privateKey, kid, sub);
        long cost = System.currentTimeMillis() - start;
        String reply = String.valueOf(data.getOrDefault("reply", "和风天气查询成功"));
        return Map.of("latencyMs", cost, "reply", reply);
    }

    private Map<String, Object> testMedia(AiModelConfig input)
    {
        String baseUrl = notBlank(input.getBaseUrl()) ? input.getBaseUrl().trim()
                : fallbackValue(SiteIntegrationKeys.GROUP_BOT_MEDIA_BASE, "GROUP_BOT_MEDIA_BASE");
        String apiKey = resolveEffectiveKey(input);
        String modelCode = notBlank(input.getModelCode()) ? input.getModelCode().trim()
                : fallbackMediaModelCode(input.getModelType());
        if (!notBlank(baseUrl) || !notBlank(apiKey) || !notBlank(modelCode))
        {
            throw new ServiceException("请先完整填写接口地址、接口密钥与模型标识后再测试");
        }
        validateExternalHttpsUrl("多模态接口地址", baseUrl);
        String normalized = normalizeMediaBaseUrl(baseUrl);
        String probeUrl = normalized.endsWith("/v1") ? normalized + "/models" : normalized + "/v1/models";
        long start = System.currentTimeMillis();
        try
        {
            HttpRequest req = HttpRequest.newBuilder(URI.create(probeUrl))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .GET()
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            long cost = System.currentTimeMillis() - start;
            if (resp.statusCode() == 401 || resp.statusCode() == 403)
            {
                throw new ServiceException("接口鉴权失败（HTTP " + resp.statusCode() + "），请核对 API Key");
            }
            if (resp.statusCode() / 100 == 2)
            {
                return Map.of("latencyMs", cost, "reply", "端点可达且密钥有效（模型：" + modelCode + "）");
            }
            if (resp.statusCode() == 404 || resp.statusCode() == 405)
            {
                return Map.of("latencyMs", cost, "reply", "端点可达（服务未开放 /models 列表，请按实际调用验证模型 " + modelCode + "）");
            }
            throw new ServiceException("上游返回 HTTP " + resp.statusCode() + "，请核对接口地址与服务状态");
        }
        catch (ServiceException ex)
        {
            throw ex;
        }
        catch (Exception ex)
        {
            throw new ServiceException("媒体服务连接失败：" + ex.getMessage());
        }
    }

    /** 向量模型测试：真实请求一次 /v1/embeddings，校验返回维度与配置一致 */
    private Map<String, Object> testEmbedding(AiModelConfig input)
    {
        int dimensions = input.getDimensions() == null ? DEFAULT_DIMENSIONS : input.getDimensions();
        long start = System.currentTimeMillis();
        try
        {
            int actual = embeddingClient.ping(input.getBaseUrl().trim(), input.getApiKey().trim(),
                    input.getModelCode().trim(), dimensions, Boolean.TRUE.equals(input.getUseProxy()));
            long cost = System.currentTimeMillis() - start;
            Map<String, Object> result = new HashMap<>();
            result.put("latencyMs", cost);
            result.put("reply", "返回 " + actual + " 维向量");
            log.info("[AiModel] 向量模型测试连接成功 model={} dim={} latency={}ms", input.getModelCode(), actual, cost);
            return result;
        }
        catch (EmbeddingClient.EmbeddingException e)
        {
            log.warn("[AiModel] 向量模型测试连接失败 model={}: {}", input.getModelCode(), e.getMessage());
            String message = e.getMessage();
            if (message.contains("404"))
            {
                message += "（接口地址可能不正确：向量请求会拼接 /v1/embeddings，请核对服务商的 OpenAI 兼容端点前缀，无需以 /v1 结尾）";
            }
            throw new ServiceException("连接失败：" + message);
        }
    }

    /** 按类型归一化：仅对话/视觉保留温度与采样参数，仅向量保留维度 */
    private void normalizeByType(AiModelConfig entity)
    {
        String type = entity.getModelType();
        if ("embedding".equals(type))
        {
            entity.setTemperature(null);
            entity.setMaxTokens(null);
            entity.setTopP(null);
        }
        else if (MEDIA_TYPES.contains(type) || BUILTIN_ONLY_TYPES.contains(type))
        {
            entity.setTemperature(null);
            entity.setMaxTokens(null);
            entity.setTopP(null);
            entity.setDimensions(null);
        }
        else
        {
            entity.setDimensions(null);
        }
    }

    /** 两个按模型生效的开关：不适用的类型一律落 0；开启出站代理要求站点已配置 AI_MODEL_PROXY_URL */
    private void normalizeFlags(AiModelConfig entity, String type)
    {
        boolean useProxy = PROXY_TYPES.contains(type) && Boolean.TRUE.equals(entity.getUseProxy());
        boolean reasoning = REASONING_TYPES.contains(type) && Boolean.TRUE.equals(entity.getIsReasoning());
        if (useProxy && !modelManager.isProxyConfigured())
        {
            throw new ServiceException("站点未配置模型出站代理，无法开启：请在部署环境 app.env 设置 AI_MODEL_PROXY_URL 后重建应用");
        }
        entity.setUseProxy(useProxy);
        entity.setIsReasoning(reasoning);
    }

    /** 普通模型新增/编辑共通校验 */
    private void validateCustom(AiModelConfig entity, boolean add)
    {
        if (notBlank(entity.getApiKey()) && !isMasked(entity.getApiKey()))
        {
            entity.setApiKey(entity.getApiKey().trim());
        }
        if (!notBlank(entity.getModelName()))
        {
            throw new ServiceException("模型名称不能为空");
        }
        if (!notBlank(entity.getProvider()) || !PROVIDERS.contains(entity.getProvider()))
        {
            throw new ServiceException("不支持的服务商类型");
        }
        if (notBlank(entity.getModelType()) && !MODEL_TYPES.contains(entity.getModelType()))
        {
            throw new ServiceException("不支持的模型类型（支持 chat/vision/embedding/image/video/voice/transcribe/video_vision）");
        }
        normalizeFlags(entity, notBlank(entity.getModelType()) ? entity.getModelType() : "chat");
        if ("embedding".equals(entity.getModelType()))
        {
            if (entity.getDimensions() == null)
            {
                entity.setDimensions(DEFAULT_DIMENSIONS);
            }
            if (entity.getDimensions() < MIN_DIMENSIONS || entity.getDimensions() > MAX_DIMENSIONS)
            {
                throw new ServiceException("向量维度取值范围为 " + MIN_DIMENSIONS + " ~ " + MAX_DIMENSIONS);
            }
        }
        if (!notBlank(entity.getApiKey()) || (add && isMasked(entity.getApiKey())))
        {
            throw new ServiceException(add ? "API Key 不能为空" : "API Key 不能为空（如需沿用原密钥请保持掩码值不变）");
        }
        if ("dashscope".equals(entity.getProvider()) && !notBlank(entity.getBaseUrl()))
        {
            entity.setBaseUrl(AiModelManager.DASHSCOPE_BASE_URL);
        }
        if (!notBlank(entity.getBaseUrl()))
        {
            throw new ServiceException("接口地址不能为空");
        }
        if (MEDIA_TYPES.contains(entity.getModelType()))
        {
            validateExternalHttpsUrl("接口地址", entity.getBaseUrl().trim());
            entity.setBaseUrl(normalizeMediaBaseUrl(entity.getBaseUrl()));
        }
        else
        {
            if (!entity.getBaseUrl().trim().startsWith("http"))
            {
                throw new ServiceException("接口地址必须以 http(s):// 开头");
            }
            entity.setBaseUrl(AiModelManager.normalizeBaseUrl(entity.getBaseUrl()));
        }
        if (!notBlank(entity.getModelCode()))
        {
            throw new ServiceException("模型标识不能为空");
        }
        if (entity.getTemperature() != null && (entity.getTemperature() < 0 || entity.getTemperature() > 2))
        {
            throw new ServiceException("温度取值范围为 0 ~ 2");
        }
    }

    /** 列表/详情返回时补齐内置项的兼容继承展示并脱敏密钥 */
    private void enrichAndMask(AiModelConfig entity)
    {
        boolean builtin = Boolean.TRUE.equals(entity.getIsBuiltin());
        String code = entity.getBuiltinCode() == null ? "" : entity.getBuiltinCode().trim();
        entity.setFixedEndpoint(builtin && FIXED_ENDPOINT_BUILTINS.contains(code));

        if (builtin)
        {
            enrichBuiltinMetadata(entity, code);
        }

        if (notBlank(entity.getApiKey()))
        {
            entity.setApiKey(mask(entity.getApiKey()));
            entity.setKeySource("db");
            return;
        }
        if (builtin)
        {
            ResolvedSecret fallback = resolveBuiltinFallbackKey(code);
            if (notBlank(fallback.value()))
            {
                entity.setApiKey(mask(fallback.value()));
                entity.setKeySource(fallback.source());
                return;
            }
        }
        entity.setApiKey("");
        entity.setKeySource("none");
    }

    private void enrichBuiltinMetadata(AiModelConfig entity, String code)
    {
        if (ExternalApiConfigProvider.BUILTIN_QWEATHER.equals(code))
        {
            if (!notBlank(entity.getBaseUrl()))
            {
                entity.setBaseUrl(fallbackValue(SiteIntegrationKeys.WEATHER_HF_HOST, "weather.hf.host"));
            }
            Map<String, String> extra = new LinkedHashMap<>(AiModelManager.parseExtraConfig(entity.getExtraConfig()));
            if (!notBlank(extra.get("kid")))
            {
                extra.put("kid", fallbackValue(SiteIntegrationKeys.WEATHER_HF_KID, "weather.hf.kid"));
            }
            if (!notBlank(extra.get("sub")))
            {
                extra.put("sub", fallbackValue(SiteIntegrationKeys.WEATHER_HF_SUB, "weather.hf.sub"));
            }
            try
            {
                entity.setExtraConfig(JSON.writeValueAsString(extra));
            }
            catch (Exception ignored) { }
            return;
        }
        if (MEDIA_TYPES.contains(entity.getModelType()))
        {
            if (!notBlank(entity.getBaseUrl()))
            {
                entity.setBaseUrl(fallbackValue(SiteIntegrationKeys.GROUP_BOT_MEDIA_BASE, "GROUP_BOT_MEDIA_BASE"));
            }
            if (!notBlank(entity.getModelCode()))
            {
                entity.setModelCode(fallbackMediaModelCode(entity.getModelType()));
            }
            if ("voice".equals(entity.getModelType()))
            {
                Map<String, String> extra = new LinkedHashMap<>(AiModelManager.parseExtraConfig(entity.getExtraConfig()));
                if (!notBlank(extra.get("voice")))
                {
                    String v = fallbackValue(SiteIntegrationKeys.GROUP_BOT_VOICE, "GROUP_BOT_VOICE");
                    extra.put("voice", notBlank(v) ? v : "alloy");
                    try
                    {
                        entity.setExtraConfig(JSON.writeValueAsString(extra));
                    }
                    catch (Exception ignored) { }
                }
            }
        }
    }

    private Map<String, Object> buildExtensionSummary()
    {
        Map<String, Object> out = new LinkedHashMap<>();
        List<String> searchProviders = new ArrayList<>();
        if (isBuiltinKeyReady(ExternalApiConfigProvider.BUILTIN_TAVILY_SEARCH))
        {
            searchProviders.add("Tavily");
        }
        if (isBuiltinKeyReady(ExternalApiConfigProvider.BUILTIN_DEEPSEEK_SEARCH) || hasActiveDeepSeekModel())
        {
            var spec = modelManager.byBuiltinCode(ExternalApiConfigProvider.BUILTIN_DEEPSEEK_SEARCH);
            if (spec.isEmpty() || spec.get().enabled())
            {
                searchProviders.add("DeepSeek 兜底");
            }
        }
        out.put("searchProviders", searchProviders);

        var weatherSpec = modelManager.byBuiltinCode(ExternalApiConfigProvider.BUILTIN_QWEATHER);
        boolean weatherEnabled = weatherSpec.map(ExternalApiConfigProvider.ApiSpec::enabled).orElse(true);
        boolean weatherReady = weatherEnabled
                && notBlank(weatherSpec.map(ExternalApiConfigProvider.ApiSpec::baseUrl).filter(AiModelConfigService::notBlank)
                        .orElseGet(() -> fallbackValue(SiteIntegrationKeys.WEATHER_HF_HOST, "weather.hf.host")))
                && notBlank(weatherSpec.map(ExternalApiConfigProvider.ApiSpec::apiKey).filter(AiModelConfigService::notBlank)
                        .orElseGet(() -> resolveBuiltinFallbackKey(ExternalApiConfigProvider.BUILTIN_QWEATHER).value()));
        out.put("weatherReady", weatherReady);

        Map<String, String> media = new LinkedHashMap<>();
        for (String type : List.of("image", "video", "voice", "transcribe", "video_vision"))
        {
            var active = modelManager.activeByType(type);
            if (active.isPresent())
            {
                String base = notBlank(active.get().baseUrl()) ? active.get().baseUrl()
                        : fallbackValue(SiteIntegrationKeys.GROUP_BOT_MEDIA_BASE, "GROUP_BOT_MEDIA_BASE");
                String key = notBlank(active.get().apiKey()) ? active.get().apiKey()
                        : resolveBuiltinFallbackKey(active.get().builtinCode()).value();
                String code = notBlank(active.get().modelCode()) ? active.get().modelCode()
                        : fallbackMediaModelCode(type);
                if (notBlank(base) && notBlank(key) && notBlank(code))
                {
                    media.put(type, active.get().modelName() + "（" + code + "）");
                }
            }
        }
        out.put("mediaActive", media);
        return out;
    }

    private boolean isBuiltinKeyReady(String code)
    {
        var spec = modelManager.byBuiltinCode(code);
        if (spec.isPresent() && !spec.get().enabled())
        {
            return false;
        }
        if (spec.isPresent() && notBlank(spec.get().apiKey()))
        {
            return true;
        }
        return notBlank(resolveBuiltinFallbackKey(code).value());
    }

    private boolean hasActiveDeepSeekModel()
    {
        for (String type : List.of("chat", "vision"))
        {
            AiModelConfig row = modelManager.activeRow(type);
            if (row != null && isDeepSeekHost(row.getBaseUrl()) && notBlank(row.getApiKey()))
            {
                return true;
            }
        }
        return false;
    }

    private String resolveEffectiveKey(AiModelConfig input)
    {
        if (notBlank(input.getApiKey()) && !isMasked(input.getApiKey()))
        {
            return input.getApiKey().trim();
        }
        if (Boolean.TRUE.equals(input.getIsBuiltin()) && notBlank(input.getBuiltinCode()))
        {
            return resolveBuiltinFallbackKey(input.getBuiltinCode()).value();
        }
        return "";
    }

    private record ResolvedSecret(String value, String source) {}

    private ResolvedSecret resolveBuiltinFallbackKey(String builtinCode)
    {
        if (!notBlank(builtinCode))
        {
            return new ResolvedSecret("", "none");
        }
        return switch (builtinCode)
        {
            case ExternalApiConfigProvider.BUILTIN_TAVILY_SEARCH ->
                    resolveFallback(SiteIntegrationKeys.GROUP_BOT_SEARCH_KEY, "GROUP_BOT_SEARCH_KEY");
            case ExternalApiConfigProvider.BUILTIN_DEEPSEEK_SEARCH ->
                    resolveFallback(SiteIntegrationKeys.GROUP_BOT_DEEPSEEK_SEARCH_KEY, "GROUP_BOT_DEEPSEEK_SEARCH_KEY");
            case ExternalApiConfigProvider.BUILTIN_QWEATHER ->
                    resolveFallback(SiteIntegrationKeys.WEATHER_HF_PRIVATE_KEY, "weather.hf.private-key");
            case ExternalApiConfigProvider.BUILTIN_MEDIA_IMAGE,
                 ExternalApiConfigProvider.BUILTIN_MEDIA_VIDEO,
                 ExternalApiConfigProvider.BUILTIN_MEDIA_VOICE,
                 ExternalApiConfigProvider.BUILTIN_MEDIA_TRANSCRIBE,
                 ExternalApiConfigProvider.BUILTIN_MEDIA_VIDEO_VISION ->
                    resolveFallback(SiteIntegrationKeys.GROUP_BOT_MEDIA_KEY, "GROUP_BOT_MEDIA_KEY");
            default -> new ResolvedSecret("", "none");
        };
    }

    private ResolvedSecret resolveFallback(String integrationKey, String envKey)
    {
        if (integrationConfig != null)
        {
            Optional<String> dbVal = integrationConfig.get(integrationKey);
            if (dbVal.isPresent() && notBlank(dbVal.get()))
            {
                return new ResolvedSecret(dbVal.get().trim(), "legacy");
            }
        }
        if (env != null && notBlank(envKey))
        {
            String v = env.getProperty(envKey);
            if (notBlank(v))
            {
                return new ResolvedSecret(v.trim(), "env");
            }
        }
        return new ResolvedSecret("", "none");
    }

    private String fallbackValue(String integrationKey, String envKey)
    {
        return resolveFallback(integrationKey, envKey).value();
    }

    private String fallbackMediaModelCode(String modelType)
    {
        if (modelType == null)
        {
            return "";
        }
        return switch (modelType)
        {
            case "image" -> fallbackValue(SiteIntegrationKeys.GROUP_BOT_IMAGE_MODEL, "GROUP_BOT_IMAGE_MODEL");
            case "video" -> fallbackValue(SiteIntegrationKeys.GROUP_BOT_VIDEO_MODEL, "GROUP_BOT_VIDEO_MODEL");
            case "voice" -> fallbackValue(SiteIntegrationKeys.GROUP_BOT_VOICE_MODEL, "GROUP_BOT_VOICE_MODEL");
            case "transcribe" -> fallbackValue(SiteIntegrationKeys.GROUP_BOT_TRANSCRIBE_MODEL, "GROUP_BOT_TRANSCRIBE_MODEL");
            case "video_vision" -> fallbackValue(SiteIntegrationKeys.GROUP_BOT_VISION_MODEL, "GROUP_BOT_VISION_MODEL");
            default -> "";
        };
    }

    private static String sanitizeQWeatherExtra(String raw)
    {
        Map<String, String> parsed = AiModelManager.parseExtraConfig(raw);
        String kid = parsed.getOrDefault("kid", "").trim();
        String sub = parsed.getOrDefault("sub", "").trim();
        if (!kid.isEmpty() && !SAFE_ID.matcher(kid).matches())
        {
            throw new ServiceException("和风天气 Kid 仅允许字母、数字、下划线和短横线");
        }
        if (!sub.isEmpty() && !SAFE_ID.matcher(sub).matches())
        {
            throw new ServiceException("和风天气 Sub 仅允许字母、数字、下划线和短横线");
        }
        Map<String, String> clean = new LinkedHashMap<>();
        clean.put("kid", kid);
        clean.put("sub", sub);
        try
        {
            return JSON.writeValueAsString(clean);
        }
        catch (Exception ex)
        {
            throw new ServiceException("和风天气扩展参数序列化失败");
        }
    }

    private static String sanitizeExtraConfig(String modelType, String raw)
    {
        if ("voice".equals(modelType))
        {
            Map<String, String> parsed = AiModelManager.parseExtraConfig(raw);
            String voice = parsed.getOrDefault("voice", "").trim();
            if (voice.length() > 64)
            {
                throw new ServiceException("语音音色长度不能超过 64 个字符");
            }
            Map<String, String> clean = new LinkedHashMap<>();
            clean.put("voice", voice.isEmpty() ? "alloy" : voice);
            try
            {
                return JSON.writeValueAsString(clean);
            }
            catch (Exception ex)
            {
                throw new ServiceException("扩展配置序列化失败");
            }
        }
        return null;
    }

    private static String normalizeMediaBaseUrl(String baseUrl)
    {
        String url = baseUrl == null ? "" : baseUrl.trim();
        return url.replaceAll("/+$", "");
    }

    private static boolean isDeepSeekHost(String baseUrl)
    {
        if (!notBlank(baseUrl))
        {
            return false;
        }
        try
        {
            return "api.deepseek.com".equalsIgnoreCase(URI.create(baseUrl.trim()).getHost());
        }
        catch (IllegalArgumentException ex)
        {
            return false;
        }
    }

    private static void validateExternalHttpsUrl(String label, String raw)
    {
        URI uri;
        try
        {
            uri = URI.create(raw);
        }
        catch (IllegalArgumentException ex)
        {
            throw new ServiceException(label + "格式无效");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equals(scheme) || host.isEmpty() || uri.getUserInfo() != null)
        {
            throw new ServiceException(label + "必须使用 HTTPS 且不含内嵌凭据");
        }
        if ("localhost".equals(host) || host.endsWith(".localhost") || host.endsWith(".local")
                || host.endsWith(".internal") || host.endsWith(".arpa"))
        {
            throw new ServiceException(label + "不允许指向本机或内网域名");
        }
        if (host.matches("^[0-9.]+$") || host.contains(":"))
        {
            try
            {
                InetAddress addr = InetAddress.getByName(host);
                if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isLinkLocalAddress()
                        || addr.isSiteLocalAddress() || addr.isMulticastAddress())
                {
                    throw new ServiceException(label + "不允许指向内网或回环 IP");
                }
            }
            catch (ServiceException ex)
            {
                throw ex;
            }
            catch (Exception ex)
            {
                throw new ServiceException(label + "IP 格式无效");
            }
        }
    }

    public static String mask(String key)
    {
        if (key == null || key.isEmpty())
        {
            return "";
        }
        String s = key.trim();
        if (s.contains("BEGIN PRIVATE KEY") || s.contains("\n"))
        {
            return "已配置私钥（长度 " + s.length() + "）";
        }
        if (s.length() <= 8)
        {
            return "****";
        }
        return s.substring(0, 3) + "****" + s.substring(s.length() - 4);
    }

    /** 是否为掩码值（前端原样回传时据此跳过密钥更新） */
    public static boolean isMasked(String key)
    {
        return key != null && (key.contains("****") || key.startsWith("已配置私钥"));
    }

    private static boolean notBlank(String s)
    {
        return s != null && !s.trim().isEmpty();
    }
}
