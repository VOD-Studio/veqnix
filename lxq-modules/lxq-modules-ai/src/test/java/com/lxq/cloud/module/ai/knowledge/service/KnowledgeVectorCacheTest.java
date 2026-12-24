package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.knowledge.entity.KbChunk;
import com.lxq.cloud.module.ai.knowledge.mapper.KbChunkMapper;
import com.lxq.cloud.module.ai.knowledge.util.VectorCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 向量缓存：按"当前向量模型签名"加载，切换模型后自动重载，旧模型的向量不参与检索 */
class KnowledgeVectorCacheTest
{
    private KbChunkMapper chunkMapper;

    private EmbeddingClient embeddingClient;

    private KnowledgeVectorCache cache;

    private static KbChunk chunk(long id, long documentId, float... vector)
    {
        KbChunk chunk = new KbChunk();
        chunk.setId(id);
        chunk.setDocumentId(documentId);
        chunk.setEmbedding(VectorCodec.encode(VectorCodec.normalize(vector.clone())));
        chunk.setEmbeddingDim(vector.length);
        return chunk;
    }

    @BeforeEach
    void setUp()
    {
        chunkMapper = mock(KbChunkMapper.class);
        embeddingClient = mock(EmbeddingClient.class);
        when(embeddingClient.signature()).thenReturn("model-a:2");
        when(embeddingClient.dimensions()).thenReturn(2);
        cache = new KnowledgeVectorCache(chunkMapper, new AiProperties(), embeddingClient);
    }

    @Test
    void loadsOnlyVectorsOfTheCurrentModelSignature()
    {
        when(chunkMapper.selectEmbeddingPage(eq("model-a:2"), anyLong(), anyInt()))
                .thenReturn(List.of(chunk(1, 10, 1f, 0f), chunk(2, 10, 0f, 1f)))
                .thenReturn(List.of());
        List<KnowledgeVectorCache.Scored> top = cache.search(new float[]{1f, 0f}, 5);
        assertEquals(2, top.size());
        assertEquals(1L, top.get(0).chunkId(), "与问句同向的块应排第一");
        assertEquals(1.0f, top.get(0).score(), 1e-6);
        verify(chunkMapper, never()).selectEmbeddingPage(eq("model-b:2"), anyLong(), anyInt());
    }

    @Test
    void switchingTheModelReloadsAndDropsOldVectors()
    {
        when(chunkMapper.selectEmbeddingPage(eq("model-a:2"), anyLong(), anyInt()))
                .thenReturn(List.of(chunk(1, 10, 1f, 0f))).thenReturn(List.of());
        when(chunkMapper.selectEmbeddingPage(eq("model-b:2"), anyLong(), anyInt()))
                .thenReturn(List.of(chunk(7, 11, 0f, 1f))).thenReturn(List.of());

        assertEquals(1L, cache.search(new float[]{1f, 0f}, 5).get(0).chunkId());

        // 管理员在模型配置里换了向量模型：下一次检索自动按新签名重载，旧向量不能再出现在结果里
        when(embeddingClient.signature()).thenReturn("model-b:2");
        List<KnowledgeVectorCache.Scored> after = cache.search(new float[]{0f, 1f}, 5);
        assertEquals(1, after.size());
        assertEquals(7L, after.get(0).chunkId());
        assertEquals(1, cache.size());
    }

    @Test
    void noEnabledModelLoadsNothing()
    {
        when(embeddingClient.signature()).thenReturn(null);
        assertTrue(cache.search(new float[]{1f, 0f}, 5).isEmpty());
        verify(chunkMapper, never()).selectEmbeddingPage(org.mockito.ArgumentMatchers.any(), anyLong(), anyInt());
    }

    @Test
    void dimensionRecordMismatchIsSkippedAsDirtyData()
    {
        KbChunk wrongDim = chunk(3, 10, 1f, 0f, 0f);
        when(chunkMapper.selectEmbeddingPage(eq("model-a:2"), anyLong(), anyInt()))
                .thenReturn(List.of(wrongDim, chunk(4, 10, 1f, 0f))).thenReturn(List.of());
        List<KnowledgeVectorCache.Scored> top = cache.search(new float[]{1f, 0f}, 5);
        assertEquals(1, top.size());
        assertEquals(4L, top.get(0).chunkId());
    }

    @Test
    void loadDocumentIsDeferredUntilFirstFullLoadThenIncremental()
    {
        // 还没做过首次全量加载：文档就绪只做驱逐，等第一次检索统一加载（避免半加载）
        cache.loadDocument(10);
        verify(chunkMapper, never()).selectEmbeddingsByDocument(anyLong(), org.mockito.ArgumentMatchers.anyString());

        when(chunkMapper.selectEmbeddingPage(eq("model-a:2"), anyLong(), anyInt())).thenReturn(List.of());
        cache.search(new float[]{1f, 0f}, 5);
        when(chunkMapper.selectEmbeddingsByDocument(10L, "model-a:2")).thenReturn(List.of(chunk(5, 10, 1f, 0f)));
        cache.loadDocument(10);
        verify(chunkMapper, atLeastOnce()).selectEmbeddingsByDocument(10L, "model-a:2");
        assertEquals(1, cache.size());

        cache.evictDocument(10);
        assertEquals(0, cache.size());
    }

    @Test
    void invalidateAllForcesReload()
    {
        when(chunkMapper.selectEmbeddingPage(eq("model-a:2"), anyLong(), anyInt())).thenReturn(List.of());
        cache.search(new float[]{1f, 0f}, 5);
        cache.search(new float[]{1f, 0f}, 5);
        verify(chunkMapper, times(1)).selectEmbeddingPage(eq("model-a:2"), anyLong(), anyInt());
        cache.invalidateAll();
        cache.search(new float[]{1f, 0f}, 5);
        verify(chunkMapper, times(2)).selectEmbeddingPage(eq("model-a:2"), anyLong(), anyInt());
    }
}
