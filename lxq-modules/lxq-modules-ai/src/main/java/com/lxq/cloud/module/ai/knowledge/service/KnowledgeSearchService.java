package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.knowledge.mapper.KbChunkMapper;
import com.lxq.cloud.module.ai.knowledge.util.QueryTerms;
import com.lxq.cloud.module.ai.knowledge.util.RrfFusion;
import com.lxq.cloud.module.ai.knowledge.vo.KbChunkHit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 知识库混合检索 + 对话前置门控。
 *
 * <p><b>检索</b>：关键词路（MySQL FULLTEXT ngram，问句先去疑问词）+ 向量路（内存暴力余弦），两路各取 20 候选，
 * RRF（k=60）融合取前 N。向量模型未启用 / 熔断 / 调用失败时只走关键词路并在 {@link SearchResult#mode()} 如实标注——
 * 绝不因向量路故障让整个检索失败。</p>
 *
 * <p><b>门控</b>（{@link #shouldMount}）：每轮对话在挂载 searchKnowledge 工具前做的一次廉价本地判断——
 * 问句二元组对关键词路 top 文档块的覆盖率达标才挂载，避免"你好""今天天气"之类每轮都多走一次工具阶段。
 * 默认纯词面判断（无外部调用）；语义换说法（"游戏里怎么算赢"）词面不重合时靠
 * {@code ai.knowledge.gate-use-embedding=true} 追加一次向量判断兜底。</p>
 *
 * @author lxq
 */
@Service
public class KnowledgeSearchService
{
    private static final Logger log = LoggerFactory.getLogger(KnowledgeSearchService.class);

    /** 每路候选数 */
    static final int CANDIDATES = 20;

    /** 门控取关键词路前几块判断 */
    private static final int GATE_TOP_CHUNKS = 5;

    /** "知识库里有无可检索内容"的缓存时长，避免每轮对话都 COUNT */
    private static final long CONTENT_CACHE_MILLIS = 30_000L;

    /** @param mode hybrid（两路）/ keyword（仅关键词：向量未启用）/ keyword-degraded（向量路本次失败，已降级） */
    public record SearchResult(List<KbChunkHit> hits, String mode)
    {
    }

    private final KbChunkMapper chunkMapper;

    private final EmbeddingClient embeddingClient;

    private final KnowledgeVectorCache vectorCache;

    private final AiProperties properties;

    private volatile long contentCheckedAt;

    private volatile boolean hasContent;

    public KnowledgeSearchService(KbChunkMapper chunkMapper, EmbeddingClient embeddingClient,
                                  KnowledgeVectorCache vectorCache, AiProperties properties)
    {
        this.chunkMapper = chunkMapper;
        this.embeddingClient = embeddingClient;
        this.vectorCache = vectorCache;
        this.properties = properties;
    }

    public SearchResult search(String query, int topK)
    {
        if (query == null || query.isBlank())
        {
            return new SearchResult(List.of(), embeddingClient.isConfigured() ? "hybrid" : "keyword");
        }
        int limit = Math.max(1, Math.min(topK, 20));
        List<KbChunkHit> keywordHits = keywordRoute(query);
        List<KnowledgeVectorCache.Scored> vectorScored = List.of();
        String mode = "keyword";
        if (embeddingClient.isConfigured())
        {
            mode = "hybrid";
            if (!embeddingClient.isAvailable())
            {
                // 断路器打开：不再发请求，直接走关键词
                mode = "keyword-degraded";
            }
            else
            {
                try
                {
                    vectorScored = vectorRoute(query);
                }
                catch (EmbeddingClient.EmbeddingException e)
                {
                    log.warn("[知识库] 向量检索失败，本次降级为关键词检索：{}", e.getMessage());
                    mode = "keyword-degraded";
                }
            }
        }
        return new SearchResult(fuse(keywordHits, vectorScored, limit), mode);
    }

    private List<KbChunkHit> keywordRoute(String query)
    {
        String keyword = QueryTerms.keywordQuery(query);
        if (keyword.isBlank())
        {
            return List.of();
        }
        try
        {
            return chunkMapper.searchByFulltext(keyword, CANDIDATES);
        }
        catch (Exception e)
        {
            // FULLTEXT 对极端输入（全是 ngram 之外的符号等）可能报错：关键词路失败不应打断向量路
            log.warn("[知识库] 关键词检索失败：{}", e.getMessage());
            return List.of();
        }
    }

    private List<KnowledgeVectorCache.Scored> vectorRoute(String query)
    {
        float[] vector = embeddingClient.embedOne(query);
        List<KnowledgeVectorCache.Scored> scored = vectorCache.search(vector, CANDIDATES);
        double floor = properties.getKnowledge().getVectorMinScore();
        return scored.stream().filter(s -> s.score() >= floor).collect(Collectors.toList());
    }

    private List<KbChunkHit> fuse(List<KbChunkHit> keywordHits, List<KnowledgeVectorCache.Scored> vectorScored, int limit)
    {
        List<Long> keywordIds = keywordHits.stream().map(KbChunkHit::getChunkId).toList();
        List<Long> vectorIds = vectorScored.stream().map(KnowledgeVectorCache.Scored::chunkId).toList();
        List<RrfFusion.Fused> fused = RrfFusion.fuse(keywordIds, vectorIds, limit);
        if (fused.isEmpty())
        {
            return List.of();
        }
        Map<Long, KbChunkHit> byId = new HashMap<>();
        keywordHits.forEach(hit -> byId.put(hit.getChunkId(), hit));
        // 只有向量路命中的块还没有文本：回库补全（同时再过一遍"启用且就绪"过滤，缓存里的过期条目在此被剔除）
        List<Long> missing = fused.stream().map(RrfFusion.Fused::id).filter(id -> !byId.containsKey(id)).toList();
        if (!missing.isEmpty())
        {
            for (KbChunkHit hit : chunkMapper.selectHitsByIds(missing))
            {
                byId.put(hit.getChunkId(), hit);
            }
        }
        List<KbChunkHit> result = new ArrayList<>(fused.size());
        for (RrfFusion.Fused item : fused)
        {
            KbChunkHit hit = byId.get(item.id());
            if (hit == null)
            {
                continue;
            }
            hit.setScore(item.score());
            hit.setKeywordRank(item.keywordRank());
            hit.setVectorRank(item.vectorRank());
            result.add(hit);
        }
        return result;
    }

    // ---------------------------------------------------------------- 门控

    /** 知识库里是否有可检索内容（30 秒缓存；文档变更不强制刷新，延迟可接受） */
    public boolean hasSearchableContent()
    {
        long now = System.currentTimeMillis();
        if (now - contentCheckedAt > CONTENT_CACHE_MILLIS)
        {
            try
            {
                hasContent = chunkMapper.countSearchableChunks() > 0;
            }
            catch (Exception e)
            {
                log.warn("[知识库] 统计可检索块失败：{}", e.getMessage());
                hasContent = false;
            }
            contentCheckedAt = now;
        }
        return hasContent;
    }

    /** 文档变更后让门控立刻感知（上传完成 / 删除 / 启停时调用） */
    public void invalidateContentCache()
    {
        contentCheckedAt = 0;
    }

    /** 这一轮对话是否需要挂载 searchKnowledge 工具；任何异常一律按"不挂载"处理，不影响正常对话 */
    public boolean shouldMount(String question)
    {
        try
        {
            if (question == null || question.isBlank() || !hasSearchableContent())
            {
                return false;
            }
            AiProperties.Knowledge config = properties.getKnowledge();
            Set<String> queryGrams = QueryTerms.bigrams(question);
            if (queryGrams.size() >= config.getGateMinHits() && lexicalHit(question, queryGrams, config))
            {
                return true;
            }
            return config.isGateUseEmbedding() && semanticHit(question, config);
        }
        catch (Exception e)
        {
            log.debug("[知识库] 门控判断异常，按不挂载处理：{}", e.getMessage());
            return false;
        }
    }

    private boolean lexicalHit(String question, Set<String> queryGrams, AiProperties.Knowledge config)
    {
        String keyword = QueryTerms.keywordQuery(question);
        List<KbChunkHit> top = chunkMapper.searchByFulltext(keyword, GATE_TOP_CHUNKS);
        for (KbChunkHit hit : top)
        {
            Set<String> chunkGrams = QueryTerms.chunkBigrams(hit.getContent());
            long overlap = queryGrams.stream().filter(chunkGrams::contains).count();
            if (overlap >= config.getGateMinHits() && (double) overlap / queryGrams.size() >= config.getGateMinCoverage())
            {
                return true;
            }
        }
        return false;
    }

    private boolean semanticHit(String question, AiProperties.Knowledge config)
    {
        if (!embeddingClient.isAvailable())
        {
            return false;
        }
        try
        {
            List<KnowledgeVectorCache.Scored> top = vectorCache.search(embeddingClient.embedOne(question), 1);
            return !top.isEmpty() && top.get(0).score() >= config.getGateVectorThreshold();
        }
        catch (EmbeddingClient.EmbeddingException e)
        {
            return false;
        }
    }
}
