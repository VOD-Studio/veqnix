package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.cloud.module.ai.knowledge.entity.KbChunk;
import com.lxq.cloud.module.ai.knowledge.entity.KbDocument;
import com.lxq.cloud.module.ai.knowledge.mapper.KbChunkMapper;
import com.lxq.cloud.module.ai.knowledge.mapper.KbDocumentMapper;
import com.lxq.cloud.module.ai.knowledge.mapper.KbImageMapper;
import com.lxq.cloud.module.ai.knowledge.service.KnowledgeDocumentService.ChunkConfig;
import com.lxq.cloud.module.ai.knowledge.util.ChunkOptions;
import com.lxq.cloud.module.ai.knowledge.util.ChunkStrategy;
import com.lxq.cloud.module.ai.knowledge.util.Chunkers;
import com.lxq.cloud.module.ai.service.AiAttachmentService;
import com.lxq.common.core.exception.ServiceException;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

/** 文档级操作：策略目录、预览、登记、重新分片的人工修改保护、重新向量化 */
class KnowledgeDocumentServiceTest
{
    /** MyBatis-Plus 的 Lambda 条件构造器需要表元数据缓存，单测里没有 Spring 容器，手工注册一次 */
    @BeforeAll
    static void registerTableInfo()
    {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), KbDocument.class);
    }

    private KbDocumentMapper documentMapper;

    private KbChunkMapper chunkMapper;

    private KbImageMapper imageMapper;

    private AiAttachmentService attachmentService;

    private KnowledgeIndexer indexer;

    private EmbeddingClient embeddingClient;

    private KbImageCaptioner captioner;

    private SpreadsheetChunkService spreadsheetChunkService;

    private KnowledgeDocumentService service;

    private KbDocument stored(String status, int editedChunks)
    {
        KbDocument doc = new KbDocument();
        doc.setId(5L);
        doc.setStatus(status);
        doc.setTitle("手册");
        doc.setFileName("手册.pdf");
        doc.setChunkStrategy("PARAGRAPH");
        when(documentMapper.selectById(5L)).thenReturn(doc);
        when(chunkMapper.countEditedAndDisabled(any())).thenReturn(editedChunks == 0 ? List.of()
                : List.of(Map.of("documentId", 5L, "edited", (Object) (long) editedChunks, "disabled", 0L)));
        return doc;
    }

    @BeforeEach
    void setUp()
    {
        documentMapper = mock(KbDocumentMapper.class);
        chunkMapper = mock(KbChunkMapper.class);
        imageMapper = mock(KbImageMapper.class);
        attachmentService = mock(AiAttachmentService.class);
        indexer = mock(KnowledgeIndexer.class);
        embeddingClient = mock(EmbeddingClient.class);
        captioner = mock(KbImageCaptioner.class);
        // 分片调度走真实静态 Chunkers（保持 preview 断言语义不变），需要结构化通道的用例单独构造真服务
        spreadsheetChunkService = mock(SpreadsheetChunkService.class);
        when(spreadsheetChunkService.chunk(anyString(), anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyBoolean(),
                any(ChunkOptions.class))).thenAnswer(inv ->
                Chunkers.chunk(inv.getArgument(2), inv.getArgument(3), inv.getArgument(4), inv.getArgument(5)));
        service = new KnowledgeDocumentService(documentMapper, chunkMapper, imageMapper, attachmentService, indexer,
                mock(KnowledgeVectorCache.class), mock(KnowledgeSearchService.class), embeddingClient, captioner,
                spreadsheetChunkService);
        when(attachmentService.requireStaticUrl(anyString())).thenAnswer(inv -> inv.getArgument(0));
        // 模拟数据库自增主键回填
        when(documentMapper.insert(any(KbDocument.class))).thenAnswer(inv ->
        {
            inv.<KbDocument>getArgument(0).setId(42L);
            return 1;
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void strategyCatalogListsEveryStrategyWithItsParameters()
    {
        Map<String, Object> catalog = service.strategies();
        List<Map<String, Object>> list = (List<Map<String, Object>>) catalog.get("strategies");
        assertEquals(ChunkStrategy.values().length, list.size());
        Map<String, Object> heading = list.stream().filter(m -> "HEADING".equals(m.get("code"))).findFirst().orElseThrow();
        assertEquals(true, heading.get("usesHeadingLevel"));
        assertEquals(false, heading.get("usesOverlap"));
        Map<String, Object> separator = list.stream().filter(m -> "SEPARATOR".equals(m.get("code"))).findFirst().orElseThrow();
        assertEquals(true, separator.get("usesSeparator"));
        assertEquals(800, ((Map<String, Object>) list.get(0).get("defaults")).get("chunkSize"));
        assertEquals(200, catalog.get("minSize"));
        assertEquals(800, catalog.get("maxSize"));
    }

    @Test
    void invalidChunkConfigIsReportedAsAServiceError()
    {
        assertThrows(ServiceException.class, () -> KnowledgeDocumentService.toOptions(new ChunkConfig("NOPE", null, null, null, null, null)));
        ServiceException e = assertThrows(ServiceException.class,
                () -> KnowledgeDocumentService.toOptions(new ChunkConfig("FIXED", 5000, null, null, null, null)));
        assertTrue(e.getMessage().contains("800"), e.getMessage());
        assertEquals(ChunkStrategy.PARAGRAPH, KnowledgeDocumentService.toOptions(null).strategy());
        assertEquals(ChunkStrategy.PARAGRAPH, KnowledgeDocumentService.toOptions(new ChunkConfig(" ", null, null, null, null, null)).strategy());
    }

    @Test
    void createStoresTheChosenStrategyAndParameters()
    {
        service.create("/statics/a.md", "a.md", 10L, "标题", "admin", new ChunkConfig("FIXED", 400, 50, false, null, null), null);
        org.mockito.ArgumentCaptor<KbDocument> saved = org.mockito.ArgumentCaptor.forClass(KbDocument.class);
        verify(documentMapper).insert(saved.capture());
        assertEquals("FIXED", saved.getValue().getChunkStrategy());
        ChunkOptions back = ChunkOptions.fromStored(saved.getValue().getChunkStrategy(), saved.getValue().getChunkParams());
        assertEquals(400, back.chunkSize());
        assertEquals(50, back.overlap());
        assertEquals(false, back.prefix());
        verify(indexer).submit(42L);
    }

    @Test
    void createWithoutConfigUsesTheDefaultParagraphStrategy()
    {
        service.create("/statics/a.md", "a.md", 10L, null, "admin", null, null);
        org.mockito.ArgumentCaptor<KbDocument> saved = org.mockito.ArgumentCaptor.forClass(KbDocument.class);
        verify(documentMapper).insert(saved.capture());
        assertEquals("PARAGRAPH", saved.getValue().getChunkStrategy());
        assertEquals("a", saved.getValue().getTitle());
    }

    @Test
    @SuppressWarnings("unchecked")
    void createWithManualChunksWritesThemDirectlyAndDefersFinalize()
    {
        when(chunkMapper.insertManualBatch(any())).thenReturn(2);
        KbDocument doc = service.create("/statics/a.md", "a.md", 10L, "标题", "admin",
                new ChunkConfig("FIXED", 400, null, null, null, null), List.of("第一块", "  ", "第二块"));
        org.mockito.ArgumentCaptor<List<KbChunk>> batch = org.mockito.ArgumentCaptor.forClass((Class) List.class);
        verify(chunkMapper).deleteByDocumentId(42L);
        verify(chunkMapper).insertManualBatch(batch.capture());
        assertEquals(2, batch.getValue().size());
        assertEquals("第二块", batch.getValue().get(1).getContent());
        assertEquals(1, batch.getValue().get(0).getEdited());
        assertEquals(1, batch.getValue().get(0).getEnabled());
        verify(documentMapper).updateCounts(42L, 2, "第一块".length() + "第二块".length());
        // 收尾（图片识别 + 向量化/就绪）统一交给异步 finalize，HTTP 线程不再同步置 READY
        verify(indexer).submitFinalize(42L);
        verify(chunkMapper, never()).insertBatch(any());
        verify(indexer, never()).submit(anyLong());
        verify(indexer, never()).submitReembed(anyLong());
        verify(documentMapper, never()).markReady(anyLong(), anyInt(), anyInt());
        verify(documentMapper, never()).toEmbedding(anyLong());
        assertEquals(KbDocument.PARSING, doc.getStatus());
    }

    @Test
    void invalidManualChunksAreRejectedBeforeAnythingIsWritten()
    {
        ServiceException empty = assertThrows(ServiceException.class, () ->
                service.create("/statics/a.md", "a.md", 10L, "标题", "admin", null, List.of(" ", "")));
        assertTrue(empty.getMessage().contains("至少保留一个分片"), empty.getMessage());
        ServiceException tooLong = assertThrows(ServiceException.class, () ->
                service.create("/statics/a.md", "a.md", 10L, "标题", "admin", null, List.of("长".repeat(801))));
        assertTrue(tooLong.getMessage().contains("801"), tooLong.getMessage());
        verify(documentMapper, never()).insert(any(KbDocument.class));
    }

    @Test
    void previewFullModeReturnsEveryChunkTogetherWithTheSourceText()
    {
        when(attachmentService.extractFullText(anyString(), anyString())).thenReturn("甲".repeat(7000));
        Map<String, Object> brief = service.preview("/statics/a.md", "a.md", "标题",
                new ChunkConfig("FIXED", 200, null, null, null, null), false);
        assertTrue(((Number) brief.get("totalChunks")).intValue() > 30, String.valueOf(brief.get("totalChunks")));
        assertEquals(30, ((Number) brief.get("shown")).intValue());
        assertFalse(brief.containsKey("text"));
        Map<String, Object> full = service.preview("/statics/a.md", "a.md", "标题",
                new ChunkConfig("FIXED", 200, null, null, null, null), true);
        assertEquals(((Number) full.get("totalChunks")).intValue(), ((List<?>) full.get("items")).size());
        assertEquals(Boolean.FALSE, full.get("textTruncated"));
        assertEquals("甲".repeat(7000), full.get("text"));
    }

    @Test
    void excelStrategyIsRejectedForNonSpreadsheetFiles()
    {
        ServiceException preview = assertThrows(ServiceException.class, () -> service.preview("/statics/a.md", "a.md", "标题",
                new ChunkConfig("EXCEL", null, null, null, null, null), false));
        assertTrue(preview.getMessage().contains("仅适用"), preview.getMessage());
        ServiceException create = assertThrows(ServiceException.class, () -> service.create("/statics/a.md", "a.md", 1L, "标题", "admin",
                new ChunkConfig("EXCEL", null, null, null, null, null), null));
        assertTrue(create.getMessage().contains("xlsx"), create.getMessage());
        verify(documentMapper, never()).insert(any(KbDocument.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void excelPreviewGoesThroughStructuredRowChunking()
    {
        List<List<String>> rows = new java.util.ArrayList<>();
        rows.add(new java.util.ArrayList<>(List.of("姓名", "部门")));
        for (int i = 1; i <= 5; i++)
        {
            rows.add(new java.util.ArrayList<>(List.of("员工" + i, "部门" + i)));
        }
        when(attachmentService.extractTables(anyString(), anyString()))
                .thenReturn(List.of(new AiAttachmentService.ExtractedTable("花名册", rows)));
        when(attachmentService.extractFullText(anyString(), anyString())).thenReturn("## 花名册\n\n| 姓名 | 部门 |");
        // 真调度服务（不被 setUp 的通用 mock 接管）
        KnowledgeDocumentService real = new KnowledgeDocumentService(documentMapper, chunkMapper, imageMapper,
                attachmentService, indexer, mock(KnowledgeVectorCache.class), mock(KnowledgeSearchService.class),
                embeddingClient, captioner, new SpreadsheetChunkService(attachmentService));
        Map<String, Object> result = real.preview("/statics/a.xlsx", "a.xlsx", "员工表",
                new ChunkConfig("EXCEL", 800, null, null, null, null), false);
        assertEquals("EXCEL", result.get("strategy"));
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        assertEquals(1, items.size());
        assertTrue(((String) items.get(0).get("content")).startsWith("【员工表 · 花名册】"), (String) items.get(0).get("content"));
    }

    @Test
    void rechunkRefusesToOverwriteManualEditsWithoutForce()
    {
        stored(KbDocument.READY, 3);
        ServiceException e = assertThrows(ServiceException.class, () -> service.rechunk(5L, null, null, false));
        assertTrue(e.getMessage().contains("3") && e.getMessage().contains("重新向量化"), e.getMessage());
        verify(documentMapper, never()).claimForRebuild(anyLong());
        verify(indexer, never()).submit(anyLong());
    }

    @Test
    void rechunkWithForceSwitchesStrategyAndSubmits()
    {
        stored(KbDocument.READY, 3);
        when(documentMapper.claimForRebuild(5L)).thenReturn(1);
        service.rechunk(5L, new ChunkConfig("HEADING", null, null, null, 3, null), null, true);
        verify(documentMapper).updateChunkConfig(eq(5L), eq("HEADING"), anyString());
        verify(indexer).submit(5L);
    }

    @Test
    void rechunkWithManualChunksOverwritesWithTheGivenPiecesInsteadOfReparsing()
    {
        stored(KbDocument.READY, 0);
        when(documentMapper.claimForRebuild(5L)).thenReturn(1);
        when(chunkMapper.insertManualBatch(any())).thenReturn(1);
        service.rechunk(5L, new ChunkConfig("FIXED", 300, null, null, null, null), List.of("整体覆盖的第一块"), false);
        verify(chunkMapper).deleteByDocumentId(5L);
        verify(chunkMapper).insertManualBatch(any());
        verify(documentMapper).updateCounts(eq(5L), eq(1), anyInt());
        verify(indexer, never()).submit(anyLong());
        verify(indexer).submitFinalize(5L);
    }

    @Test
    void rechunkWithInvalidManualChunksIsRejectedBeforeClaiming()
    {
        stored(KbDocument.READY, 0);
        ServiceException e = assertThrows(ServiceException.class, () -> service.rechunk(5L, null, List.of("  "), false));
        assertTrue(e.getMessage().contains("至少保留一个分片"), e.getMessage());
        verify(documentMapper, never()).claimForRebuild(anyLong());
    }

    @Test
    void rechunkOfAProcessingDocumentIsRejected()
    {
        stored(KbDocument.PARSING, 0);
        when(documentMapper.claimForRebuild(5L)).thenReturn(0);
        assertThrows(ServiceException.class, () -> service.rechunk(5L, null, null, false));
        verify(indexer, never()).submit(anyLong());
    }

    @Test
    void renameKeepsManualEditsInsteadOfRechunking()
    {
        stored(KbDocument.READY, 2);
        String warning = service.rename(5L, "新标题");
        assertTrue(warning != null && warning.contains("2") && warning.contains("重新分片"), warning);
        verify(documentMapper, never()).claimForRebuild(anyLong());
    }

    @Test
    void renameRechunksWhenNothingWasEditedByHand()
    {
        stored(KbDocument.READY, 0);
        when(documentMapper.claimForRebuild(5L)).thenReturn(1);
        assertEquals(null, service.rename(5L, "新标题"));
        verify(indexer).submit(5L);
    }

    @Test
    void reembedNeedsAnEnabledEmbeddingModel()
    {
        stored(KbDocument.READY, 0);
        when(embeddingClient.isConfigured()).thenReturn(false);
        assertThrows(ServiceException.class, () -> service.reembed(5L));
        assertThrows(ServiceException.class, () -> service.reembedAll());
        verify(indexer, never()).submitReembed(anyLong());
    }

    @Test
    void reembedClaimsAReadyDocumentAndKeepsItsChunks()
    {
        stored(KbDocument.READY, 4);
        when(embeddingClient.isConfigured()).thenReturn(true);
        when(documentMapper.claimForReembed(5L)).thenReturn(1);
        service.reembed(5L);
        verify(indexer).submitReembed(5L);
        // 重新向量化不重新解析、不覆盖人工修改：不会走重建
        verify(documentMapper, never()).claimForRebuild(anyLong());
    }

    @Test
    void reembedOfANonReadyDocumentIsRejected()
    {
        stored(KbDocument.FAILED, 0);
        when(embeddingClient.isConfigured()).thenReturn(true);
        when(documentMapper.claimForReembed(5L)).thenReturn(0);
        assertThrows(ServiceException.class, () -> service.reembed(5L));
    }

    @Test
    void reembedAllReembedsReadyDocsAndRechunksFailedOnes()
    {
        when(embeddingClient.isConfigured()).thenReturn(true);
        KbDocument ready = new KbDocument();
        ready.setId(1L);
        ready.setStatus(KbDocument.READY);
        KbDocument failed = new KbDocument();
        failed.setId(2L);
        failed.setStatus(KbDocument.FAILED);
        when(documentMapper.selectList(any())).thenReturn(List.of(ready, failed));
        when(documentMapper.claimForReembed(1L)).thenReturn(1);
        when(documentMapper.claimForRebuild(2L)).thenReturn(1);
        assertEquals(2, service.reembedAll());
        verify(indexer).submitReembed(1L);
        verify(indexer).submit(2L);
    }
}
