package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.knowledge.entity.KbChunk;
import com.lxq.cloud.module.ai.knowledge.mapper.KbChunkMapper;
import com.lxq.cloud.module.ai.knowledge.util.VectorCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 向量内存缓存 + 暴力余弦检索（数据在 MySQL BLOB，缓存只是加速副本）。
 *
 * <p>首次检索时懒加载启用且就绪文档里"由当前向量模型生成"的全部向量；之后文档上传完成 / 启停 / 删除 / 重建时按文档增量刷新。
 * 后台切换了向量模型（签名 模型标识:维度 变化）后，下一次检索自动丢弃旧缓存并按新签名重载——
 * 旧模型生成的向量即使维度恰好相同也不可与新模型的问句向量比较，所以按签名而不是只按维度过滤，
 * 这类文档在后台显示为"需全量重建"。向量已 L2 归一化，相似度即点积。
 * 内存预算 {@code ai.knowledge.cache-max-mb}：超出预算的块不再载入（只告警一次，检索退化为
 * "部分向量 + 关键词路"，不会 OOM）。2 万块 × 512 维约 40MB，远在预算内。</p>
 *
 * @author lxq
 */
@Component
public class KnowledgeVectorCache
{
    private static final Logger log = LoggerFactory.getLogger(KnowledgeVectorCache.class);

    private static final int PAGE_SIZE = 500;

    /** 每条目对象头/map 节点等固定开销估算（字节） */
    private static final int ENTRY_OVERHEAD = 96;

    private record Entry(long documentId, float[] vector)
    {
    }

    public record Scored(long chunkId, float score)
    {
    }

    private final KbChunkMapper chunkMapper;

    private final AiProperties properties;

    private final EmbeddingClient embeddingClient;

    private final Map<Long, Entry> entries = new ConcurrentHashMap<>();

    /** 缓存对应的向量签名；与当前启用模型不一致就要重载 */
    private volatile String loadedSignature;

    private volatile boolean loaded;

    private volatile boolean overBudgetWarned;

    public KnowledgeVectorCache(KbChunkMapper chunkMapper, AiProperties properties, EmbeddingClient embeddingClient)
    {
        this.chunkMapper = chunkMapper;
        this.properties = properties;
        this.embeddingClient = embeddingClient;
    }

    /** 缓存中的向量条数（后台状态展示用；未加载时为 0） */
    public int size()
    {
        return entries.size();
    }

    /** 丢弃全部并在下次检索时重新加载（全量重建前调用） */
    public synchronized void invalidateAll()
    {
        entries.clear();
        loaded = false;
        loadedSignature = null;
        overBudgetWarned = false;
    }

    /** 文档删除 / 停用 / 重建前：移除其全部向量 */
    public void evictDocument(long documentId)
    {
        entries.values().removeIf(entry -> entry.documentId() == documentId);
    }

    /** 文档变为"启用且就绪"后：把其向量载入缓存（先清旧，保证重建后不留旧块） */
    public synchronized void loadDocument(long documentId)
    {
        evictDocument(documentId);
        String signature = embeddingClient.signature();
        if (!loaded || signature == null || !signature.equals(loadedSignature))
        {
            // 尚未做过全量懒加载（或模型已切换）：留给下一次检索统一重载，避免这里先加载一个文档造成"半加载"假象
            return;
        }
        for (KbChunk chunk : chunkMapper.selectEmbeddingsByDocument(documentId, signature))
        {
            if (!put(chunk, embeddingClient.dimensions()))
            {
                break;
            }
        }
    }

    /** 暴力 top-K：返回按相似度从高到低的 (chunkId, 余弦) */
    public List<Scored> search(float[] query, int topK)
    {
        ensureLoaded();
        PriorityQueue<Scored> heap = new PriorityQueue<>(Comparator.comparingDouble(Scored::score));
        for (Map.Entry<Long, Entry> item : entries.entrySet())
        {
            float score = VectorCodec.dot(query, item.getValue().vector());
            if (Float.isNaN(score))
            {
                continue;
            }
            if (heap.size() < topK)
            {
                heap.add(new Scored(item.getKey(), score));
            }
            else if (score > heap.peek().score())
            {
                heap.poll();
                heap.add(new Scored(item.getKey(), score));
            }
        }
        List<Scored> result = new ArrayList<>(heap);
        result.sort(Comparator.comparingDouble(Scored::score).reversed());
        return result;
    }

    private void ensureLoaded()
    {
        String signature = embeddingClient.signature();
        if (loaded && Objects.equals(signature, loadedSignature))
        {
            return;
        }
        synchronized (this)
        {
            if (loaded && Objects.equals(signature, loadedSignature))
            {
                return;
            }
            entries.clear();
            overBudgetWarned = false;
            boolean full = true;
            if (signature != null)
            {
                int dimensions = embeddingClient.dimensions();
                long afterId = 0;
                while (true)
                {
                    List<KbChunk> page = chunkMapper.selectEmbeddingPage(signature, afterId, PAGE_SIZE);
                    if (page.isEmpty())
                    {
                        break;
                    }
                    for (KbChunk chunk : page)
                    {
                        afterId = chunk.getId();
                        if (!put(chunk, dimensions))
                        {
                            full = false;
                            break;
                        }
                    }
                    if (!full || page.size() < PAGE_SIZE)
                    {
                        break;
                    }
                }
            }
            loadedSignature = signature;
            loaded = true;
            log.info("[知识库] 向量缓存加载完成：{} 条（模型签名 {}）{}", entries.size(), signature,
                    full ? "" : "（已达内存预算，未载入全部）");
        }
    }

    /** @return false 表示已达内存预算，调用方应停止继续载入 */
    private boolean put(KbChunk chunk, int expectedDim)
    {
        if (chunk.getEmbedding() == null || chunk.getEmbeddingDim() == null || chunk.getEmbeddingDim() != expectedDim)
        {
            // 签名对得上但维度记录不符属于脏数据：跳过，等管理员全量重建
            return true;
        }
        long budget = properties.getKnowledge().getCacheMaxMb() * 1024L * 1024L;
        long perEntry = (long) expectedDim * Float.BYTES + ENTRY_OVERHEAD;
        if ((entries.size() + 1L) * perEntry > budget)
        {
            if (!overBudgetWarned)
            {
                overBudgetWarned = true;
                log.warn("[知识库] 向量缓存已达内存预算 {}MB，后续向量不再载入（可调大 ai.knowledge.cache-max-mb）",
                        properties.getKnowledge().getCacheMaxMb());
            }
            return false;
        }
        try
        {
            entries.put(chunk.getId(), new Entry(chunk.getDocumentId(), VectorCodec.decode(chunk.getEmbedding(), expectedDim)));
        }
        catch (IllegalArgumentException e)
        {
            log.warn("[知识库] 跳过损坏向量 chunk={}：{}", chunk.getId(), e.getMessage());
        }
        return true;
    }
}
