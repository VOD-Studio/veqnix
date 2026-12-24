package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.knowledge.mapper.KbChunkMapper;
import com.lxq.cloud.module.ai.knowledge.vo.KbChunkHit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 混合检索的降级语义 + 对话前置门控 */
class KnowledgeSearchServiceTest
{
    private KbChunkMapper chunkMapper;

    private EmbeddingClient embeddingClient;

    private KnowledgeVectorCache vectorCache;

    private AiProperties properties;

    private KnowledgeSearchService service;

    private static KbChunkHit hit(long id, String content)
    {
        KbChunkHit hit = new KbChunkHit();
        hit.setChunkId(id);
        hit.setDocumentId(1L);
        hit.setSeq((int) id);
        hit.setTitle("牛马杀说明");
        hit.setContent(content);
        return hit;
    }

    @BeforeEach
    void setUp()
    {
        chunkMapper = mock(KbChunkMapper.class);
        embeddingClient = mock(EmbeddingClient.class);
        vectorCache = mock(KnowledgeVectorCache.class);
        properties = new AiProperties();
        service = new KnowledgeSearchService(chunkMapper, embeddingClient, vectorCache, properties);
    }

    // ------------------------------------------------------------ 检索

    @Test
    void embeddingDisabledUsesKeywordOnly()
    {
        when(embeddingClient.isConfigured()).thenReturn(false);
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenReturn(List.of(hit(1, "a"), hit(2, "b")));
        KnowledgeSearchService.SearchResult result = service.search("牛马杀怎么玩", 6);
        assertEquals("keyword", result.mode());
        assertEquals(List.of(1L, 2L), result.hits().stream().map(KbChunkHit::getChunkId).toList());
        verify(embeddingClient, never()).embedOne(anyString());
    }

    @Test
    void embeddingFailureDegradesToKeywordInsteadOfFailing()
    {
        when(embeddingClient.isConfigured()).thenReturn(true);
        when(embeddingClient.isAvailable()).thenReturn(true);
        when(embeddingClient.embedOne(anyString())).thenThrow(new EmbeddingClient.EmbeddingException("HTTP 500"));
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenReturn(List.of(hit(1, "a")));
        KnowledgeSearchService.SearchResult result = service.search("牛马杀怎么玩", 6);
        assertEquals("keyword-degraded", result.mode());
        assertEquals(1, result.hits().size(), "向量路失败不能影响关键词结果");
    }

    @Test
    void openBreakerSkipsEmbeddingCall()
    {
        when(embeddingClient.isConfigured()).thenReturn(true);
        when(embeddingClient.isAvailable()).thenReturn(false);
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenReturn(List.of(hit(1, "a")));
        assertEquals("keyword-degraded", service.search("牛马杀怎么玩", 6).mode());
        verify(embeddingClient, never()).embedOne(anyString());
    }

    @Test
    void hybridFusesBothRoutesAndFetchesVectorOnlyChunks()
    {
        when(embeddingClient.isConfigured()).thenReturn(true);
        when(embeddingClient.isAvailable()).thenReturn(true);
        when(embeddingClient.embedOne(anyString())).thenReturn(new float[]{1f});
        // 关键词路：1、2；向量路：3、1（3 只在向量路，需回库补全文本）
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenReturn(List.of(hit(1, "a"), hit(2, "b")));
        when(vectorCache.search(org.mockito.ArgumentMatchers.any(float[].class), anyInt())).thenReturn(List.of(
                new KnowledgeVectorCache.Scored(3, 0.9f), new KnowledgeVectorCache.Scored(1, 0.8f)));
        when(chunkMapper.selectHitsByIds(anyCollection())).thenReturn(List.of(hit(3, "c")));

        KnowledgeSearchService.SearchResult result = service.search("牛马杀怎么玩", 6);
        assertEquals("hybrid", result.mode());
        assertEquals(1L, result.hits().get(0).getChunkId(), "两路都命中的块应排第一");
        assertEquals(3, result.hits().size());
        assertTrue(result.hits().stream().anyMatch(h -> h.getChunkId() == 3L && "c".equals(h.getContent())));
    }

    @Test
    void vectorHitBelowFloorIsIgnored()
    {
        when(embeddingClient.isConfigured()).thenReturn(true);
        when(embeddingClient.isAvailable()).thenReturn(true);
        when(embeddingClient.embedOne(anyString())).thenReturn(new float[]{1f});
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenReturn(List.of());
        when(vectorCache.search(org.mockito.ArgumentMatchers.any(float[].class), anyInt()))
                .thenReturn(List.of(new KnowledgeVectorCache.Scored(9, 0.1f)));
        assertTrue(service.search("无关问题测试", 6).hits().isEmpty());
        verify(chunkMapper, never()).selectHitsByIds(anyList());
    }

    @Test
    void vectorFloorIsConfigurable()
    {
        properties.getKnowledge().setVectorMinScore(0.05);
        when(embeddingClient.isConfigured()).thenReturn(true);
        when(embeddingClient.isAvailable()).thenReturn(true);
        when(embeddingClient.embedOne(anyString())).thenReturn(new float[]{1f});
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenReturn(List.of());
        when(vectorCache.search(org.mockito.ArgumentMatchers.any(float[].class), anyInt()))
                .thenReturn(List.of(new KnowledgeVectorCache.Scored(9, 0.1f)));
        when(chunkMapper.selectHitsByIds(anyCollection())).thenReturn(List.of(hit(9, "x")));
        List<KbChunkHit> hits = service.search("无关问题测试", 6).hits();
        assertEquals(1, hits.size());
        assertEquals(1, hits.get(0).getVectorRank());
    }

    @Test
    void blankQueryReturnsNothingWithoutTouchingDb()
    {
        assertTrue(service.search("  ", 6).hits().isEmpty());
        verify(chunkMapper, never()).searchByFulltext(anyString(), anyInt());
    }

    // ------------------------------------------------------------ 门控

    private static final String NMS_CHUNK = "【牛马杀说明 > 胜负条件】\n老板阵营在公账破产时获胜，牛马阵营在老板出局时获胜。牛马杀是一款身份推理卡牌游戏。";

    @Test
    void gateMountsOnTopicalQuestion()
    {
        when(chunkMapper.countSearchableChunks()).thenReturn(10L);
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenReturn(List.of(hit(1, NMS_CHUNK)));
        assertTrue(service.shouldMount("牛马杀的胜负条件是什么"));
    }

    @Test
    void gateStaysShutForChitChat()
    {
        when(chunkMapper.countSearchableChunks()).thenReturn(10L);
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenReturn(List.of(hit(1, NMS_CHUNK)));
        assertFalse(service.shouldMount("你好"));
        assertFalse(service.shouldMount("今天天气怎么样"));
        assertFalse(service.shouldMount("帮我写一首诗"));
    }

    @Test
    void gateStaysShutWhenFulltextHitIsOnlyIncidental()
    {
        // FULLTEXT 因一个共有词捞到了块，但二元组覆盖率不够——不应挂载
        when(chunkMapper.countSearchableChunks()).thenReturn(10L);
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenReturn(List.of(hit(1, NMS_CHUNK)));
        assertFalse(service.shouldMount("帮我分析一下今年的销售额增长情况和趋势预测"));
    }

    @Test
    void gateStaysShutWhenKnowledgeBaseIsEmpty()
    {
        when(chunkMapper.countSearchableChunks()).thenReturn(0L);
        assertFalse(service.shouldMount("牛马杀的胜负条件是什么"));
        verify(chunkMapper, never()).searchByFulltext(anyString(), anyInt());
    }

    @Test
    void gateSwallowsErrorsAndDoesNotMount()
    {
        when(chunkMapper.countSearchableChunks()).thenReturn(10L);
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenThrow(new RuntimeException("db down"));
        assertFalse(service.shouldMount("牛马杀的胜负条件是什么"));
    }

    @Test
    void semanticGateRescuesParaphraseWhenEnabled()
    {
        properties.getKnowledge().setGateUseEmbedding(true);
        when(chunkMapper.countSearchableChunks()).thenReturn(10L);
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenReturn(List.of());
        when(embeddingClient.isAvailable()).thenReturn(true);
        when(embeddingClient.embedOne(anyString())).thenReturn(new float[]{1f});
        when(vectorCache.search(org.mockito.ArgumentMatchers.any(float[].class), anyInt()))
                .thenReturn(List.of(new KnowledgeVectorCache.Scored(1, 0.7f)));
        assertTrue(service.shouldMount("游戏里怎么算赢"));

        when(vectorCache.search(org.mockito.ArgumentMatchers.any(float[].class), anyInt()))
                .thenReturn(List.of(new KnowledgeVectorCache.Scored(1, 0.3f)));
        assertFalse(service.shouldMount("游戏里怎么算赢"));
    }

    @Test
    void semanticGateIsOffByDefault()
    {
        when(chunkMapper.countSearchableChunks()).thenReturn(10L);
        when(chunkMapper.searchByFulltext(anyString(), anyInt())).thenReturn(List.of());
        assertFalse(service.shouldMount("游戏里怎么算赢"));
        verify(embeddingClient, never()).embedOne(anyString());
    }
}
