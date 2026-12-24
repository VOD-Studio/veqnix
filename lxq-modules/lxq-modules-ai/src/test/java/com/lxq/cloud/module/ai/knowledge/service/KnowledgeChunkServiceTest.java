package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.cloud.module.ai.knowledge.entity.KbChunk;
import com.lxq.cloud.module.ai.knowledge.entity.KbDocument;
import com.lxq.cloud.module.ai.knowledge.mapper.KbChunkMapper;
import com.lxq.cloud.module.ai.knowledge.mapper.KbDocumentMapper;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 分片的人工编辑：改/增/停用/删，向量重算与失败降级，文档状态守卫 */
class KnowledgeChunkServiceTest
{
    private KbChunkMapper chunkMapper;

    private KbDocumentMapper documentMapper;

    private EmbeddingClient embeddingClient;

    private KnowledgeVectorCache vectorCache;

    private KnowledgeSearchService searchService;

    private KnowledgeChunkService service;

    private KbDocument doc(String status)
    {
        KbDocument doc = new KbDocument();
        doc.setId(1L);
        doc.setStatus(status);
        return doc;
    }

    private KbChunk chunk()
    {
        KbChunk chunk = new KbChunk();
        chunk.setId(10L);
        chunk.setDocumentId(1L);
        return chunk;
    }

    @BeforeEach
    void setUp()
    {
        chunkMapper = mock(KbChunkMapper.class);
        documentMapper = mock(KbDocumentMapper.class);
        embeddingClient = mock(EmbeddingClient.class);
        vectorCache = mock(KnowledgeVectorCache.class);
        searchService = mock(KnowledgeSearchService.class);
        service = new KnowledgeChunkService(chunkMapper, documentMapper, embeddingClient, vectorCache, searchService);
        when(chunkMapper.selectById(10L)).thenReturn(chunk());
        when(documentMapper.selectById(1L)).thenReturn(doc(KbDocument.READY));
        when(chunkMapper.countAndChars(1L)).thenReturn(Map.of("cnt", 3L, "chars", 120L));
        when(chunkMapper.updateContent(anyLong(), anyString(), anyInt(), any(), any(), any())).thenReturn(1);
    }

    @Test
    void editRegeneratesTheVectorWhenAModelIsEnabled()
    {
        when(embeddingClient.signature()).thenReturn("m:2");
        when(embeddingClient.embedOne("新内容")).thenReturn(new float[]{1f, 0f});
        KnowledgeChunkService.EditResult result = service.update(10L, "  新内容  ");
        assertTrue(result.vectorized());
        assertNull(result.warning());
        verify(chunkMapper).updateContent(eq(10L), eq("新内容"), eq(3), any(byte[].class), eq(2), eq("m:2"));
        // 同步文档计数 + 刷新缓存 + 让门控感知
        verify(documentMapper).refreshCounts(1L, 3, 120);
        verify(vectorCache).evictDocument(1L);
        verify(vectorCache).loadDocument(1L);
        verify(searchService).invalidateContentCache();
    }

    @Test
    void embeddingFailureStillSavesTheTextAndClearsTheStaleVector()
    {
        when(embeddingClient.signature()).thenReturn("m:2");
        when(embeddingClient.embedOne(anyString())).thenThrow(new EmbeddingClient.EmbeddingException("HTTP 500"));
        KnowledgeChunkService.EditResult result = service.update(10L, "新内容");
        assertFalse(result.vectorized());
        assertNotNull(result.warning());
        assertTrue(result.warning().contains("HTTP 500") && result.warning().contains("重新向量化"), result.warning());
        // 文字存进去了，旧向量清掉（它对应的是旧文字）
        verify(chunkMapper).updateContent(eq(10L), eq("新内容"), eq(3), eq(null), eq(null), eq(null));
    }

    @Test
    void editWithoutAnyEmbeddingModelIsPlainTextUpdateWithoutWarning()
    {
        when(embeddingClient.signature()).thenReturn(null);
        KnowledgeChunkService.EditResult result = service.update(10L, "新内容");
        assertFalse(result.vectorized());
        assertNull(result.warning(), "没启用向量模型是正常状态，不是警告");
        verify(embeddingClient, never()).embedOne(anyString());
    }

    @Test
    void contentIsValidated()
    {
        assertThrows(ServiceException.class, () -> service.update(10L, "   "));
        ServiceException tooLong = assertThrows(ServiceException.class, () -> service.update(10L, "长".repeat(801)));
        assertTrue(tooLong.getMessage().contains("800") && tooLong.getMessage().contains("801"), tooLong.getMessage());
        service.update(10L, "长".repeat(800));
    }

    @Test
    void notReadyDocumentCannotBeEdited()
    {
        for (String status : new String[]{KbDocument.PARSING, KbDocument.EMBEDDING, KbDocument.FAILED})
        {
            when(documentMapper.selectById(1L)).thenReturn(doc(status));
            assertThrows(ServiceException.class, () -> service.update(10L, "x"), status);
            assertThrows(ServiceException.class, () -> service.delete(10L), status);
            assertThrows(ServiceException.class, () -> service.setEnabled(10L, 0), status);
            assertThrows(ServiceException.class, () -> service.add(1L, "x"), status);
        }
        verify(chunkMapper, never()).deleteById(anyLong());
    }

    @Test
    void missingChunkOrDocumentIsReported()
    {
        assertThrows(ServiceException.class, () -> service.update(99L, "x"));
        when(documentMapper.selectById(1L)).thenReturn(null);
        assertThrows(ServiceException.class, () -> service.add(1L, "x"));
        assertThrows(ServiceException.class, () -> service.page(1L, 1, 20, null));
    }

    @Test
    void addAppendsAfterTheLastSeqAndMarksItEdited()
    {
        when(chunkMapper.maxSeq(1L)).thenReturn(4);
        when(chunkMapper.idBySeq(1L, 5)).thenReturn(77L);
        when(embeddingClient.signature()).thenReturn(null);
        KnowledgeChunkService.EditResult result = service.add(1L, "补充资料");
        assertEquals(77L, result.chunkId());
        verify(chunkMapper).insertEdited(1L, 5, "补充资料", 4, null, null, null);
        verify(documentMapper).refreshCounts(1L, 3, 120);
    }

    @Test
    void addRejectsWhenTheDocumentIsFull()
    {
        when(chunkMapper.maxSeq(1L)).thenReturn(1999);
        assertThrows(ServiceException.class, () -> service.add(1L, "x"));
        verify(chunkMapper, never()).insertEdited(anyLong(), anyInt(), anyString(), anyInt(), any(), any(), any());
    }

    @Test
    void enableFlagIsValidatedAndRefreshesTheCache()
    {
        assertThrows(ServiceException.class, () -> service.setEnabled(10L, 2));
        service.setEnabled(10L, 0);
        verify(chunkMapper).updateEnabled(10L, 0);
        verify(vectorCache).evictDocument(1L);
        verify(searchService).invalidateContentCache();
    }

    @Test
    void deleteRemovesTheChunkAndRefreshesCounts()
    {
        service.delete(10L);
        verify(chunkMapper).deleteById(10L);
        verify(documentMapper).refreshCounts(1L, 3, 120);
        verify(vectorCache).loadDocument(1L);
    }

    @Test
    void pageClampsSizeAndPassesKeywordAndSignature()
    {
        when(embeddingClient.signature()).thenReturn("m:2");
        service.page(1L, 3, 9999, "  发布  ");
        verify(chunkMapper).selectChunkPage(1L, "m:2", "发布", 200, 100);
        verify(chunkMapper).countChunks(1L, "发布");
        when(embeddingClient.signature()).thenReturn(null);
        service.page(1L, 1, 20, "");
        verify(chunkMapper).selectChunkPage(1L, "", null, 0, 20);
    }
}
