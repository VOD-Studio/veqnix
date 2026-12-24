package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.cloud.module.ai.entity.AiModelConfig;
import com.lxq.cloud.module.ai.knowledge.service.EmbeddingClient;
import com.lxq.cloud.module.ai.mapper.AiModelConfigMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * AI 模型配置服务：CRUD + 互斥启停（同类型仅一个启用：chat 文本 / vision 视觉 / embedding 向量各一）+ 测试连接。
 * API Key 对外脱敏（前3+****+后4），编辑回传掩码值时不覆盖库存密钥。
 *
 * @author lxq
 */
@Service
@RequiredArgsConstructor
public class AiModelConfigService
{
    private static final Logger log = LoggerFactory.getLogger(AiModelConfigService.class);

    /** 服务商白名单 */
    private static final Set<String> PROVIDERS = Set.of("kimi", "dashscope", "custom");

    /** 模型类型白名单：chat 文本对话 / vision 视觉多模态 / embedding 向量（知识库检索） */
    private static final Set<String> MODEL_TYPES = Set.of("chat", "vision", "embedding");

    /** 向量维度的合理范围（百炼 v4 支持 64~2048，OpenAI 3-large 最高 3072） */
    private static final int MIN_DIMENSIONS = 64;

    private static final int MAX_DIMENSIONS = 4096;

    private static final int DEFAULT_DIMENSIONS = 512;

    private final AiModelConfigMapper mapper;
    private final AiModelManager modelManager;
    private final EmbeddingClient embeddingClient;

    public Page<AiModelConfig> page(int pageNum, int pageSize, String modelName, String provider, String status, String modelType)
    {
        Page<AiModelConfig> result = mapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<AiModelConfig>()
                        .eq(AiModelConfig::getDelFlag, "0")
                        .like(notBlank(modelName), AiModelConfig::getModelName, modelName)
                        .eq(notBlank(provider), AiModelConfig::getProvider, provider)
                        .eq(notBlank(status), AiModelConfig::getStatus, status)
                        .eq(notBlank(modelType), AiModelConfig::getModelType, modelType)
                        .orderByDesc(AiModelConfig::getId));
        result.getRecords().forEach(this::maskKey);
        return result;
    }

    public AiModelConfig getById(Long id)
    {
        AiModelConfig entity = mapper.selectById(id);
        if (entity != null)
        {
            maskKey(entity);
        }
        return entity;
    }

    /**
     * 当前生效信息（前端顶部横幅）：文本模型启用行（脱敏）+ 来源；视觉模型同构（未启用为 null/空）
     */
    public Map<String, Object> current()
    {
        Map<String, Object> info = new HashMap<>();
        AiModelConfig row = modelManager.activeRow();
        if (row != null)
        {
            maskKey(row);
            info.put("model", row);
        }
        info.put("source", modelManager.getCurrentSource());
        AiModelConfig visionRow = modelManager.activeRow("vision");
        if (visionRow != null)
        {
            maskKey(visionRow);
            info.put("visionModel", visionRow);
        }
        info.put("visionSource", modelManager.getVisionSource());
        AiModelConfig embeddingRow = modelManager.activeRow("embedding");
        if (embeddingRow != null)
        {
            maskKey(embeddingRow);
            info.put("embeddingModel", embeddingRow);
        }
        return info;
    }

    public void add(AiModelConfig entity)
    {
        validate(entity, true);
        if (!notBlank(entity.getModelType()))
        {
            entity.setModelType("chat");
        }
        entity.setStatus("1");
        entity.setDelFlag("0");
        normalizeByType(entity);
        mapper.insert(entity);
    }

    public void update(AiModelConfig entity)
    {
        if (entity.getId() == null || mapper.selectById(entity.getId()) == null)
        {
            throw new ServiceException("模型配置不存在");
        }
        validate(entity, false);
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
                .set(AiModelConfig::getRemark, entity.getRemark());
        // 编辑态 API Key 回传的是掩码 → 不更新库存密钥
        if (notBlank(entity.getApiKey()) && !isMasked(entity.getApiKey()))
        {
            wrapper.set(AiModelConfig::getApiKey, entity.getApiKey().trim());
        }
        mapper.update(null, wrapper);
        // 改动的是当前启用行 → 立即重载生效
        if ("0".equals(mapper.selectById(entity.getId()).getStatus()))
        {
            modelManager.refresh();
        }
    }

    /**
     * 互斥启用（按类型收窄）：同类型（chat/vision）其余行停用 + 本行启用
     * （同一事务；MySQL 行锁自然串行化并发启用）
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
        mapper.update(null, new LambdaUpdateWrapper<AiModelConfig>()
                .eq(AiModelConfig::getModelType, modelType)
                .eq(AiModelConfig::getStatus, "0")
                .set(AiModelConfig::getStatus, "1"));
        mapper.update(null, new LambdaUpdateWrapper<AiModelConfig>()
                .eq(AiModelConfig::getId, id)
                .set(AiModelConfig::getStatus, "0"));
        modelManager.refresh();
        log.info("[AiModel] 启用模型配置 id={}（{}，类型 {}），同类型其余模型已自动停用", id, row.getModelName(), modelType);
    }

    /**
     * 停用：文本模型停用后回退 Nacos 兜底配置；视觉模型停用即不识别图片；向量模型停用即知识库仅关键词检索
     */
    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public void disable(Long id)
    {
        AiModelConfig row = mapper.selectById(id);
        if (row == null)
        {
            throw new ServiceException("模型配置不存在");
        }
        mapper.update(null, new LambdaUpdateWrapper<AiModelConfig>()
                .eq(AiModelConfig::getId, id)
                .set(AiModelConfig::getStatus, "1"));
        modelManager.refresh();
        log.info("[AiModel] 停用模型配置 id={}（{}，类型 {}）", id, row.getModelName(), row.getModelType());
    }

    public void delete(Long id)
    {
        mapper.deleteById(id);
        // 删除的可能是启用行 → 重载（无启用行时自动回退兜底）
        modelManager.refresh();
    }

    /**
     * 测试连接：按给定配置临时构建模型，真实调用一次并返回耗时与回复摘要。
     * id 有值且 apiKey 为掩码时使用库存密钥（未保存的表单可直接测试）。
     */
    public Map<String, Object> test(AiModelConfig input)
    {
        if (input.getId() != null && isMasked(input.getApiKey()))
        {
            AiModelConfig stored = mapper.selectById(input.getId());
            if (stored != null)
            {
                input.setApiKey(stored.getApiKey());
            }
        }
        validate(input, false);
        if ("embedding".equals(input.getModelType()))
        {
            return testEmbedding(input);
        }
        OpenAiChatModel model = modelManager.build(input.getBaseUrl().trim(), input.getApiKey().trim(),
                input.getModelCode().trim(), input.getTemperature(), input.getMaxTokens(), input.getTopP());
        long start = System.currentTimeMillis();
        try
        {
            ChatResponse response = CompletableFuture.supplyAsync(() ->
                            model.call(new Prompt("请只回复两个字：连接成功")))
                    .get(15, TimeUnit.SECONDS);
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
            // 404 多为端点路径错误（spring-ai 自动拼 /v1/chat/completions，前缀已归一化仍 404 说明地址本身不对）
            if (message.contains("404"))
            {
                message += "（接口地址可能不正确，请核对服务商的 OpenAI 兼容端点前缀，无需以 /v1 结尾）";
            }
            throw new ServiceException("连接失败：" + message);
        }
    }

    /** 向量模型测试：真实请求一次 /v1/embeddings，校验返回维度与配置一致 */
    private Map<String, Object> testEmbedding(AiModelConfig input)
    {
        int dimensions = input.getDimensions() == null ? DEFAULT_DIMENSIONS : input.getDimensions();
        long start = System.currentTimeMillis();
        try
        {
            int actual = embeddingClient.ping(input.getBaseUrl().trim(), input.getApiKey().trim(), input.getModelCode().trim(), dimensions);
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

    /** 按类型归一化：向量模型不使用对话参数，其余类型不带维度 */
    private void normalizeByType(AiModelConfig entity)
    {
        if ("embedding".equals(entity.getModelType()))
        {
            entity.setTemperature(null);
            entity.setMaxTokens(null);
            entity.setTopP(null);
        }
        else
        {
            entity.setDimensions(null);
        }
    }

    /** 新增/编辑共通校验（掩码回传表示沿用库存密钥） */
    private void validate(AiModelConfig entity, boolean add)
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
            throw new ServiceException("服务商仅支持 kimi / dashscope / custom");
        }
        if (notBlank(entity.getModelType()) && !MODEL_TYPES.contains(entity.getModelType()))
        {
            throw new ServiceException("模型类型仅支持 chat（文本对话）/ vision（视觉多模态）/ embedding（向量）");
        }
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
        if (!entity.getBaseUrl().trim().startsWith("http"))
        {
            throw new ServiceException("接口地址必须以 http(s):// 开头");
        }
        // 归一化前缀（剥掉结尾 / 、/chat/completions、/v1），spring-ai 会自动拼完整路径
        entity.setBaseUrl(AiModelManager.normalizeBaseUrl(entity.getBaseUrl()));
        if (!notBlank(entity.getModelCode()))
        {
            throw new ServiceException("模型标识不能为空");
        }
        if (entity.getTemperature() != null && (entity.getTemperature() < 0 || entity.getTemperature() > 2))
        {
            throw new ServiceException("温度取值范围为 0 ~ 2");
        }
    }

    /** API Key 脱敏：前3 + **** + 后4（短密钥全掩码） */
    private void maskKey(AiModelConfig entity)
    {
        if (entity.getApiKey() != null && !entity.getApiKey().isEmpty())
        {
            entity.setApiKey(mask(entity.getApiKey()));
        }
    }

    public static String mask(String key)
    {
        if (key.length() <= 8)
        {
            return "****";
        }
        return key.substring(0, 3) + "****" + key.substring(key.length() - 4);
    }

    /** 是否为掩码值（前端原样回传时据此跳过密钥更新） */
    public static boolean isMasked(String key)
    {
        return key != null && key.contains("****");
    }

    private static boolean notBlank(String s)
    {
        return s != null && !s.trim().isEmpty();
    }
}
