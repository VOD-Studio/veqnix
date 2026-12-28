package com.lxq.cloud.module.ai.knowledge.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lxq.cloud.module.ai.knowledge.util.VectorCodec;
import com.lxq.cloud.module.ai.service.AiModelManager;
import com.lxq.cloud.module.ai.service.AiModelManager.EmbeddingSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 向量模型客户端：OpenAI 兼容 {@code POST {端点前缀}/v1/embeddings}（百炼 text-embedding-v4 等）。
 *
 * <p>连接参数来自后台「AI助手→模型配置」里启用的向量模型（{@link AiModelManager#getEmbedding()}），
 * 与文本/视觉模型一样热切换、无需重启；没有启用行时 {@link #isConfigured()} 为 false，知识库只走关键词检索。
 * 端点前缀沿用文本模型的填法（不带 /v1，结尾多余的 /v1 会被归一化掉），这里统一拼 /v1/embeddings。</p>
 *
 * <p>返回值均已 L2 归一化。带断路器：连续 {@value #BREAKER_THRESHOLD} 次失败后熔断 {@value #BREAKER_OPEN_SECONDS} 秒，
 * 熔断期内直接抛 {@link EmbeddingException}，调用方（检索）据此降级为纯关键词；索引流程则把文档置 FAILED 待重建。
 * 管理员切换了向量模型（签名变化）时断路器自动复位。</p>
 *
 * @author lxq
 */
@Component
public class EmbeddingClient
{
    private static final Logger log = LoggerFactory.getLogger(EmbeddingClient.class);

    static final int BREAKER_THRESHOLD = 5;

    static final int BREAKER_OPEN_SECONDS = 30;

    /** 单次请求文本条数：百炼上限 10，其他兼容端点一般更宽松，统一取 10 最稳 */
    static final int BATCH_SIZE = 10;

    static final int TIMEOUT_SECONDS = 20;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AiModelManager modelManager;

    private final HttpClient httpClient;

    /** 经站点出站代理发送时使用的客户端（惰性取自 AiModelManager；站点未配置代理时保持 null） */
    private volatile HttpClient proxyHttpClient;

    private final AtomicInteger consecutiveFailures = new AtomicInteger();

    private final AtomicLong openUntilMillis = new AtomicLong();

    /** 断路器计数对应的模型；被切换后计数作废 */
    private volatile String breakerOwner = "";

    public EmbeddingClient(AiModelManager modelManager)
    {
        this.modelManager = modelManager;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    /** 后台启用了向量模型（不含断路器状态） */
    public boolean isConfigured()
    {
        return modelManager.getEmbedding() != null;
    }

    /** 当前可用：已配置且断路器未打开 */
    public boolean isAvailable()
    {
        EmbeddingSpec spec = modelManager.getEmbedding();
        if (spec == null)
        {
            return false;
        }
        syncBreaker(spec);
        return System.currentTimeMillis() >= openUntilMillis.get();
    }

    /** 当前向量维度（未启用为 0） */
    public int dimensions()
    {
        EmbeddingSpec spec = modelManager.getEmbedding();
        return spec == null ? 0 : spec.dimensions();
    }

    /** 当前向量签名（模型标识:维度），未启用为 null；入库与缓存按它区分"哪个模型生成的向量" */
    public String signature()
    {
        EmbeddingSpec spec = modelManager.getEmbedding();
        return spec == null ? null : spec.signature();
    }

    /** 模型被切换：旧模型的失败计数/熔断状态不应牵连新模型 */
    private void syncBreaker(EmbeddingSpec spec)
    {
        String owner = spec.signature() + "@" + spec.source();
        if (!owner.equals(breakerOwner))
        {
            synchronized (this)
            {
                if (!owner.equals(breakerOwner))
                {
                    breakerOwner = owner;
                    consecutiveFailures.set(0);
                    openUntilMillis.set(0);
                }
            }
        }
    }

    /** 单条文本（检索问句） */
    public float[] embedOne(String text)
    {
        return embedBatch(List.of(text)).get(0);
    }

    /** 批量向量化：按 BATCH_SIZE 切请求，结果顺序与输入一致 */
    public List<float[]> embedBatch(List<String> texts)
    {
        EmbeddingSpec spec = modelManager.getEmbedding();
        if (spec == null)
        {
            throw new EmbeddingException("未启用向量模型（请在「AI助手→模型配置」新增并启用向量模型）");
        }
        syncBreaker(spec);
        long open = openUntilMillis.get();
        if (System.currentTimeMillis() < open)
        {
            throw new EmbeddingException("向量模型连续失败，已熔断，" + ((open - System.currentTimeMillis()) / 1000 + 1) + " 秒后重试");
        }
        List<float[]> result = new ArrayList<>(texts.size());
        for (int from = 0; from < texts.size(); from += BATCH_SIZE)
        {
            List<String> part = texts.subList(from, Math.min(texts.size(), from + BATCH_SIZE));
            result.addAll(requestWithBreaker(spec, part));
        }
        return result;
    }

    /**
     * 测试连接（模型配置页用）：按给定参数真实请求一次，不进断路器、不依赖是否启用。
     * 维度与配置不符会抛 EmbeddingException（"期望 X，实际 Y"）。
     *
     * @param useProxy  是否经站点出站代理发出
     * @return 实际返回的向量维度
     */
    public int ping(String baseUrl, String apiKey, String modelCode, int dimensions, boolean useProxy)
    {
        EmbeddingSpec spec = new EmbeddingSpec(AiModelManager.normalizeBaseUrl(baseUrl), apiKey, modelCode, dimensions, "test", useProxy);
        return request(spec, List.of("连接测试")).get(0).length;
    }

    /** 按快照选客户端：未开代理直连；开了代理但站点未配置代理地址时明确报错（计入断路器，检索降级为关键词） */
    private HttpClient clientFor(EmbeddingSpec spec)
    {
        if (!spec.useProxy())
        {
            return httpClient;
        }
        HttpClient proxy = proxyHttpClient;
        if (proxy == null)
        {
            proxy = modelManager.proxyHttpClient();
            if (proxy == null)
            {
                throw new EmbeddingException("站点未配置模型出站代理（请在部署环境设置 AI_MODEL_PROXY_URL）");
            }
            proxyHttpClient = proxy;
        }
        return proxy;
    }

    private List<float[]> requestWithBreaker(EmbeddingSpec spec, List<String> part)
    {
        try
        {
            List<float[]> vectors = request(spec, part);
            consecutiveFailures.set(0);
            return vectors;
        }
        catch (EmbeddingException e)
        {
            recordFailure();
            throw e;
        }
    }

    private void recordFailure()
    {
        if (consecutiveFailures.incrementAndGet() >= BREAKER_THRESHOLD)
        {
            openUntilMillis.set(System.currentTimeMillis() + BREAKER_OPEN_SECONDS * 1000L);
            consecutiveFailures.set(0);
            log.warn("向量模型连续失败 {} 次，熔断 {} 秒", BREAKER_THRESHOLD, BREAKER_OPEN_SECONDS);
        }
    }

    private List<float[]> request(EmbeddingSpec spec, List<String> part)
    {
        String body;
        try
        {
            ObjectNode root = MAPPER.createObjectNode();
            root.put("model", spec.modelCode());
            ArrayNode input = root.putArray("input");
            part.forEach(input::add);
            root.put("dimensions", spec.dimensions());
            root.put("encoding_format", "float");
            body = MAPPER.writeValueAsString(root);
        }
        catch (IOException e)
        {
            throw new EmbeddingException("构造向量请求失败：" + e.getMessage());
        }
        HttpRequest request;
        try
        {
            request = HttpRequest.newBuilder(URI.create(spec.baseUrl() + "/v1/embeddings"))
                    .timeout(Duration.ofSeconds(TIMEOUT_SECONDS))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + spec.apiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
        }
        catch (IllegalArgumentException e)
        {
            throw new EmbeddingException("向量模型接口地址不合法：" + spec.baseUrl());
        }
        HttpClient client = clientFor(spec);
        HttpResponse<String> response;
        try
        {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            throw new EmbeddingException("向量请求被中断");
        }
        catch (IOException e)
        {
            throw new EmbeddingException("向量模型请求失败：" + e.getClass().getSimpleName() + " " + e.getMessage());
        }
        if (response.statusCode() / 100 != 2)
        {
            throw new EmbeddingException("向量模型返回 HTTP " + response.statusCode() + "：" + abbreviate(response.body()));
        }
        return parse(response.body(), part.size(), spec.dimensions());
    }

    /** 解析响应；按 data[].index 回填保证顺序，维度或条数不符一律视为失败（不让半截向量入库） */
    static List<float[]> parse(String json, int expectedCount, int expectedDim)
    {
        JsonNode data;
        try
        {
            data = MAPPER.readTree(json).path("data");
        }
        catch (IOException e)
        {
            throw new EmbeddingException("向量响应不是合法 JSON：" + abbreviate(json));
        }
        if (!data.isArray() || data.size() != expectedCount)
        {
            throw new EmbeddingException("向量响应条数不符：期望 " + expectedCount + "，实际 " + (data.isArray() ? data.size() : 0));
        }
        float[][] ordered = new float[expectedCount][];
        for (int i = 0; i < data.size(); i++)
        {
            JsonNode item = data.get(i);
            int index = item.has("index") ? item.get("index").asInt(i) : i;
            JsonNode embedding = item.path("embedding");
            if (index < 0 || index >= expectedCount || !embedding.isArray() || embedding.size() != expectedDim)
            {
                throw new EmbeddingException("向量维度不符：配置的是 " + expectedDim + " 维，模型实际返回 "
                        + (embedding.isArray() ? embedding.size() : 0) + " 维（请核对「向量维度」或换支持该维度的模型）");
            }
            float[] vector = new float[expectedDim];
            for (int d = 0; d < expectedDim; d++)
            {
                vector[d] = (float) embedding.get(d).asDouble();
            }
            ordered[index] = VectorCodec.normalize(vector);
        }
        List<float[]> result = new ArrayList<>(expectedCount);
        for (float[] vector : ordered)
        {
            if (vector == null)
            {
                throw new EmbeddingException("向量响应 index 重复或缺失");
            }
            result.add(vector);
        }
        return result;
    }

    private static String abbreviate(String text)
    {
        if (text == null)
        {
            return "";
        }
        String flat = text.replaceAll("\\s+", " ");
        return flat.length() > 200 ? flat.substring(0, 200) + "…" : flat;
    }

    /** 向量模型调用失败（网络/HTTP/响应格式/熔断） */
    public static class EmbeddingException extends RuntimeException
    {
        public EmbeddingException(String message)
        {
            super(message);
        }
    }
}
