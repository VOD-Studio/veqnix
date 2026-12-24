package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.cloud.module.ai.knowledge.entity.KbChunk;
import com.lxq.cloud.module.ai.knowledge.entity.KbDocument;
import com.lxq.cloud.module.ai.knowledge.mapper.KbChunkMapper;
import com.lxq.cloud.module.ai.knowledge.mapper.KbDocumentMapper;
import com.lxq.cloud.module.ai.knowledge.util.ChunkKit;
import com.lxq.cloud.module.ai.knowledge.util.ChunkOptions;
import com.lxq.cloud.module.ai.knowledge.util.VectorCodec;
import com.lxq.cloud.module.ai.knowledge.vo.KbChunkVO;
import com.lxq.common.core.exception.ServiceException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 分片的查看与人工编辑：看每个分片的内容/向量状态，改正文、停用、删除、手工追加。
 *
 * <p>只允许在文档 READY 时编辑——处理中的文档分片正在被索引任务整体重写，此时改会被覆盖或写出孤儿行。
 * 每次变更都同步文档的分片数/字数、刷新该文档的向量缓存与门控的"有无内容"缓存。</p>
 *
 * <p>改正文会<b>重新生成这一块的向量</b>：向量模型可用就同步重算；不可用/失败时分片内容照常保存、向量清空
 * （旧向量对应的是旧文字，留着只会误导检索），并把原因作为 warning 返回，之后可「重新向量化」补齐。</p>
 *
 * @author lxq
 */
@Service
public class KnowledgeChunkService
{
    private final KbChunkMapper chunkMapper;

    private final KbDocumentMapper documentMapper;

    private final EmbeddingClient embeddingClient;

    private final KnowledgeVectorCache vectorCache;

    private final KnowledgeSearchService searchService;

    public KnowledgeChunkService(KbChunkMapper chunkMapper, KbDocumentMapper documentMapper, EmbeddingClient embeddingClient,
                                 KnowledgeVectorCache vectorCache, KnowledgeSearchService searchService)
    {
        this.chunkMapper = chunkMapper;
        this.documentMapper = documentMapper;
        this.embeddingClient = embeddingClient;
        this.vectorCache = vectorCache;
        this.searchService = searchService;
    }

    /** 编辑/新增的返回：vectorized=这一块是否已有当前模型的向量；warning 非空表示已保存但向量没生成成功 */
    public record EditResult(Long chunkId, boolean vectorized, String warning)
    {
    }

    /** 分页结果 */
    public record ChunkPage(List<KbChunkVO> rows, long total)
    {
    }

    // ---------------------------------------------------------------- 查看

    public ChunkPage page(Long documentId, int pageNum, int pageSize, String keyword)
    {
        if (documentMapper.selectById(documentId) == null)
        {
            throw new ServiceException("文档不存在");
        }
        int size = Math.min(Math.max(pageSize, 1), 100);
        int offset = Math.max(pageNum - 1, 0) * size;
        String kw = keyword == null || keyword.isBlank() ? null : keyword.trim();
        // 未启用向量模型时 signature 为空串：任何已有向量都按"与当前模型不一致"展示
        String signature = embeddingClient.signature() == null ? "" : embeddingClient.signature();
        return new ChunkPage(chunkMapper.selectChunkPage(documentId, signature, kw, offset, size),
                chunkMapper.countChunks(documentId, kw));
    }

    // ---------------------------------------------------------------- 编辑

    public EditResult update(Long chunkId, String content)
    {
        KbChunk chunk = requireChunk(chunkId);
        requireEditable(chunk.getDocumentId());
        String text = validateContent(content);
        Embedded embedded = embed(text);
        if (chunkMapper.updateContent(chunkId, text, text.length(), embedded.bytes, embedded.dim, embedded.model) == 0)
        {
            throw new ServiceException("分片已不存在，请刷新");
        }
        afterChange(chunk.getDocumentId());
        return new EditResult(chunkId, embedded.bytes != null, embedded.warning);
    }

    /** 在文档末尾追加一个分片（手工补充资料） */
    public EditResult add(Long documentId, String content)
    {
        requireEditable(documentId);
        String text = validateContent(content);
        int seq = chunkMapper.maxSeq(documentId) + 1;
        if (seq >= ChunkKit.MAX_CHUNKS)
        {
            throw new ServiceException("单个文档最多 " + ChunkKit.MAX_CHUNKS + " 个分片");
        }
        Embedded embedded = embed(text);
        try
        {
            chunkMapper.insertEdited(documentId, seq, text, text.length(), embedded.bytes, embedded.dim, embedded.model);
        }
        catch (DuplicateKeyException e)
        {
            throw new ServiceException("同时有人在新增分片，请刷新后重试");
        }
        afterChange(documentId);
        return new EditResult(chunkMapper.idBySeq(documentId, seq), embedded.bytes != null, embedded.warning);
    }

    /** 启停单个分片：停用后不参与检索（关键词与向量两路都排除），数据保留 */
    public void setEnabled(Long chunkId, int enabled)
    {
        if (enabled != 0 && enabled != 1)
        {
            throw new ServiceException("enabled 只能是 0 或 1");
        }
        KbChunk chunk = requireChunk(chunkId);
        requireEditable(chunk.getDocumentId());
        chunkMapper.updateEnabled(chunkId, enabled);
        afterChange(chunk.getDocumentId());
    }

    public void delete(Long chunkId)
    {
        KbChunk chunk = requireChunk(chunkId);
        requireEditable(chunk.getDocumentId());
        chunkMapper.deleteById(chunkId);
        afterChange(chunk.getDocumentId());
    }

    // ---------------------------------------------------------------- 内部

    private KbChunk requireChunk(Long chunkId)
    {
        KbChunk chunk = chunkMapper.selectById(chunkId);
        if (chunk == null)
        {
            throw new ServiceException("分片不存在或已被删除");
        }
        return chunk;
    }

    private void requireEditable(Long documentId)
    {
        KbDocument doc = documentMapper.selectById(documentId);
        if (doc == null)
        {
            throw new ServiceException("文档不存在");
        }
        if (!KbDocument.READY.equals(doc.getStatus()))
        {
            throw new ServiceException("文档正在处理或索引失败，暂不能编辑分片，请等待处理完成");
        }
    }

    private static String validateContent(String content)
    {
        String text = content == null ? "" : content.strip();
        if (text.isEmpty())
        {
            throw new ServiceException("分片内容不能为空");
        }
        if (text.length() > ChunkOptions.MAX_SIZE)
        {
            throw new ServiceException("单个分片不超过 " + ChunkOptions.MAX_SIZE + " 字（AI 助手单片段展示上限），当前 "
                    + text.length() + " 字，请拆成多个分片");
        }
        return text;
    }

    private record Embedded(byte[] bytes, Integer dim, String model, String warning)
    {
    }

    /** 重新生成这一块的向量；没有可用向量模型就返回空向量（不算警告），调用失败返回空向量 + 警告 */
    private Embedded embed(String text)
    {
        String signature = embeddingClient.signature();
        if (signature == null)
        {
            return new Embedded(null, null, null, null);
        }
        try
        {
            float[] vector = embeddingClient.embedOne(text);
            return new Embedded(VectorCodec.encode(vector), vector.length, signature, null);
        }
        catch (EmbeddingClient.EmbeddingException e)
        {
            return new Embedded(null, null, null, "已保存，但向量生成失败（" + e.getMessage()
                    + "）：这个分片暂时只能被关键词检索，可稍后点「重新向量化」补齐");
        }
    }

    /** 分片变更后：同步文档计数、刷新该文档的向量缓存、让门控感知内容变化 */
    private void afterChange(Long documentId)
    {
        Map<String, Object> counts = chunkMapper.countAndChars(documentId);
        documentMapper.refreshCounts(documentId, ((Number) counts.get("cnt")).intValue(), ((Number) counts.get("chars")).intValue());
        vectorCache.evictDocument(documentId);
        vectorCache.loadDocument(documentId);
        searchService.invalidateContentCache();
    }
}
