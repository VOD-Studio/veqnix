package com.lxq.cloud.module.ai.knowledge.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.ai.knowledge.entity.KbChunk;
import com.lxq.cloud.module.ai.knowledge.entity.KbDocument;
import com.lxq.cloud.module.ai.knowledge.entity.KbImage;
import com.lxq.cloud.module.ai.knowledge.mapper.KbChunkMapper;
import com.lxq.cloud.module.ai.knowledge.mapper.KbDocumentMapper;
import com.lxq.cloud.module.ai.knowledge.mapper.KbImageMapper;
import com.lxq.cloud.module.ai.knowledge.util.ChunkKit;
import com.lxq.cloud.module.ai.knowledge.util.ChunkOptions;
import com.lxq.cloud.module.ai.knowledge.util.ChunkStrategy;
import com.lxq.cloud.module.ai.knowledge.util.Chunkers;
import com.lxq.cloud.module.ai.service.AiAttachmentService;
import com.lxq.common.core.exception.ServiceException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 知识库文档管理：登记（选分片策略）/ 预览分片 / 列表 / 启停 / 改名 / 重新分片 / 重新向量化 / 删除。
 *
 * <p>文件本身仍走平台文件服务上传（拿到 /statics/ 地址后来这里登记），这里只管 kb_* 表与索引任务。
 * 每个改变"可检索集合"的操作都同步刷新向量缓存与门控的"有无内容"缓存。</p>
 *
 * <p><b>两种"重建"别混</b>：<ul>
 * <li>重新分片 = 重新解析文件、按（可更换的）策略重切、重新向量化——会<b>覆盖人工修改过的分片</b>，有人工修改时必须 force 确认；</li>
 * <li>重新向量化 = 保留现有分片文本（含人工修改），只按当前向量模型重算向量——换向量模型/启用向量模型之后用它。</li>
 * </ul></p>
 *
 * @author lxq
 */
@Service
public class KnowledgeDocumentService
{
    /** 知识库收的格式：txt/md/pdf/docx + doc 老格式 + xlsx/xls 表格（2026-11-15 起，Excel 走专用行分块） */
    static final Set<String> SUPPORTED_EXTENSIONS = Set.of("txt", "md", "pdf", "docx", "doc", "xlsx", "xls");

    private static final int TITLE_MAX = 120;

    /** 预览最多返回的分片条数（总数照实返回） */
     static final int PREVIEW_ITEMS = 30;

    /** 全屏工作台左栏原文的返回上限（超长截断并标记，避免单次响应过大） */
    static final int TEXT_MAX = 400_000;

    private final KbDocumentMapper documentMapper;

    private final KbChunkMapper chunkMapper;

    private final KbImageMapper imageMapper;

    private final AiAttachmentService attachmentService;

    private final KnowledgeIndexer indexer;

    private final KnowledgeVectorCache vectorCache;

    private final KnowledgeSearchService searchService;

    private final EmbeddingClient embeddingClient;

    private final KbImageCaptioner captioner;

    private final SpreadsheetChunkService spreadsheetChunkService;

    public KnowledgeDocumentService(KbDocumentMapper documentMapper, KbChunkMapper chunkMapper, KbImageMapper imageMapper,
                                    AiAttachmentService attachmentService, KnowledgeIndexer indexer,
                                    KnowledgeVectorCache vectorCache, KnowledgeSearchService searchService,
                                    EmbeddingClient embeddingClient, KbImageCaptioner captioner,
                                    SpreadsheetChunkService spreadsheetChunkService)
    {
        this.documentMapper = documentMapper;
        this.chunkMapper = chunkMapper;
        this.imageMapper = imageMapper;
        this.attachmentService = attachmentService;
        this.indexer = indexer;
        this.vectorCache = vectorCache;
        this.searchService = searchService;
        this.embeddingClient = embeddingClient;
        this.captioner = captioner;
        this.spreadsheetChunkService = spreadsheetChunkService;
    }

    // ---------------------------------------------------------------- 分片策略目录与预览

    /** 用户在表单里选的分片配置（任一字段为空取该策略默认值） */
    public record ChunkConfig(String strategy, Integer chunkSize, Integer overlap, Boolean prefix,
                              Integer headingLevel, String separator)
    {
    }

    /** 把用户输入转成校验过的 ChunkOptions；非法参数的消息直接展示给用户 */
    public static ChunkOptions toOptions(ChunkConfig config)
    {
        try
        {
            if (config == null)
            {
                return ChunkOptions.defaults(ChunkStrategy.PARAGRAPH);
            }
            ChunkStrategy strategy = config.strategy() == null || config.strategy().isBlank()
                    ? ChunkStrategy.PARAGRAPH
                    : ChunkStrategy.of(config.strategy()).orElseThrow(() -> new IllegalArgumentException("不支持的分片策略：" + config.strategy()));
            return ChunkOptions.of(strategy, config.chunkSize(), config.overlap(), config.prefix(), config.headingLevel(), config.separator());
        }
        catch (IllegalArgumentException e)
        {
            throw new ServiceException(e.getMessage());
        }
    }

    /** 策略目录（前端动态渲染表单用）：每种策略的名称/说明/用到哪些参数/默认值，以及全局参数范围 */
    public Map<String, Object> strategies()
    {
        List<Map<String, Object>> list = new ArrayList<>();
        for (ChunkStrategy strategy : ChunkStrategy.values())
        {
            ChunkOptions d = ChunkOptions.defaults(strategy);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", strategy.name());
            item.put("label", strategy.label());
            item.put("description", strategy.description());
            item.put("usesOverlap", strategy.usesOverlap());
            item.put("usesHeadingLevel", strategy.usesHeadingLevel());
            item.put("usesSeparator", strategy.usesSeparator());
            item.put("usesPrefix", strategy.usesPrefixToggle());
            Map<String, Object> defaults = new LinkedHashMap<>();
            defaults.put("chunkSize", d.chunkSize());
            defaults.put("overlap", d.overlap());
            defaults.put("prefix", d.prefix());
            defaults.put("headingLevel", d.headingLevel());
            defaults.put("separator", d.separator());
            item.put("defaults", defaults);
            list.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("strategies", list);
        result.put("minSize", ChunkOptions.MIN_SIZE);
        result.put("maxSize", ChunkOptions.MAX_SIZE);
        result.put("maxOverlap", ChunkOptions.MAX_OVERLAP);
        return result;
    }

    /**
     * 预览：不入库，按选定策略对已上传的文件试切一遍。默认返回分片总数与前 {@value #PREVIEW_ITEMS} 个分片；
     * {@code full=true}（全屏分片工作台用）返回全部分片与原文文本（超 {@value #TEXT_MAX} 字截断并标记）。
     * 解析大 PDF 可能要几秒，前端应提示等待。imageCount 为 docx 里提取到的图片数（仅计数不落盘，
     * 工作台据此提示"入库时自动识别"，识别发生在登记后的异步索引里）。
     */
    public Map<String, Object> preview(String fileUrl, String fileName, String title, ChunkConfig config, boolean full)
    {
        String url = attachmentService.requireStaticUrl(fileUrl);
        String name = requireSupportedName(fileName);
        ChunkOptions options = toOptions(config);
        requireStrategyForFile(name, options);
        String text = attachmentService.extractFullText(url, name);
        if (text.isBlank())
        {
            throw new ServiceException("未解析出任何文本（扫描版 PDF / 纯图片文档需先做文字识别或启用视觉模型）");
        }
        List<String> chunks;
        try
        {
            chunks = spreadsheetChunkService.chunk(url, name, normalizeTitle(title, name), text,
                    name.toLowerCase(Locale.ROOT).endsWith(".md"), options);
        }
        catch (IllegalStateException e)
        {
            throw new ServiceException(e.getMessage());
        }
        int imageCount = 0;
        try
        {
            imageCount = attachmentService.extractImages(url, name).size();
        }
        catch (Exception e)
        {
            // 图片提取失败不挡预览（正文试切照常），入库索引时会再试并记失败原因
        }
        List<Map<String, Object>> items = new ArrayList<>();
        int max = 0;
        long total = 0;
        int limit = full ? chunks.size() : PREVIEW_ITEMS;
        for (int i = 0; i < chunks.size(); i++)
        {
            total += chunks.get(i).length();
            max = Math.max(max, chunks.get(i).length());
            if (i < limit)
            {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("seq", i);
                item.put("content", chunks.get(i));
                item.put("charCount", chunks.get(i).length());
                items.add(item);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("strategy", options.strategy().name());
        result.put("charCount", text.length());
        result.put("totalChunks", chunks.size());
        result.put("avgChars", chunks.isEmpty() ? 0 : total / chunks.size());
        result.put("maxChars", max);
        result.put("shown", items.size());
        result.put("imageCount", imageCount);
        result.put("items", items);
        if (full)
        {
            result.put("text", text.length() > TEXT_MAX ? text.substring(0, TEXT_MAX) : text);
            result.put("textTruncated", text.length() > TEXT_MAX);
        }
        return result;
    }

    /** 全屏分片工作台左栏：按需重新解析源文件取原文（不入库；解析大文件可能要几秒） */
    public Map<String, Object> sourceText(Long id)
    {
        KbDocument doc = get(id);
        String text = attachmentService.extractFullText(doc.getFileUrl(), doc.getFileName());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("charCount", text.length());
        result.put("truncated", text.length() > TEXT_MAX);
        result.put("text", text.length() > TEXT_MAX ? text.substring(0, TEXT_MAX) : text);
        return result;
    }

    // ---------------------------------------------------------------- 列表与登记

    public Page<KbDocument> page(int pageNum, int pageSize, String title, String status, Integer enabled)
    {
        LambdaQueryWrapper<KbDocument> wrapper = new LambdaQueryWrapper<KbDocument>()
                .like(title != null && !title.isBlank(), KbDocument::getTitle, title == null ? null : title.trim())
                .eq(status != null && !status.isBlank(), KbDocument::getStatus, status)
                .eq(enabled != null, KbDocument::getEnabled, enabled)
                .orderByDesc(KbDocument::getId);
        Page<KbDocument> page = documentMapper.selectPage(new Page<>(pageNum, Math.min(Math.max(pageSize, 1), 100)), wrapper);
        decorate(page.getRecords());
        return page;
    }

    /** 补上每个文档被人工修改/停用的分片数与图片数（列表上提示"重新分片会覆盖"/"N 张图片待识别"用） */
    private void decorate(List<KbDocument> docs)
    {
        if (docs.isEmpty())
        {
            return;
        }
        List<Long> ids = docs.stream().map(KbDocument::getId).collect(Collectors.toList());
        Map<Long, Map<String, Object>> stats = chunkMapper.countEditedAndDisabled(ids)
                .stream().collect(Collectors.toMap(m -> ((Number) m.get("documentId")).longValue(), m -> m));
        Map<Long, Map<String, Object>> images = imageMapper.countByDocuments(ids)
                .stream().collect(Collectors.toMap(m -> ((Number) m.get("documentId")).longValue(), m -> m));
        for (KbDocument doc : docs)
        {
            Map<String, Object> s = stats.get(doc.getId());
            doc.setEditedChunks(s == null || s.get("edited") == null ? 0 : ((Number) s.get("edited")).intValue());
            doc.setDisabledChunks(s == null || s.get("disabled") == null ? 0 : ((Number) s.get("disabled")).intValue());
            Map<String, Object> img = images.get(doc.getId());
            doc.setImageCount(img == null || img.get("total") == null ? 0 : ((Number) img.get("total")).intValue());
            doc.setImageFailedCount(img == null || img.get("failed") == null ? 0 : ((Number) img.get("failed")).intValue());
        }
    }

    public KbDocument get(Long id)
    {
        KbDocument doc = documentMapper.selectById(id);
        if (doc == null)
        {
            throw new ServiceException("文档不存在");
        }
        decorate(List.of(doc));
        return doc;
    }

    /**
     * 登记已上传的文件并提交异步索引；同一文件地址只能登记一次。
     * {@code chunks} 非空 = 全屏工作台里编辑过的分片集合：跳过自动分片，按给定内容直接落库（edited=1），
     * 未启用向量模型时当场就绪，否则交给重新向量化链路补向量。
     */
    public KbDocument create(String fileUrl, String fileName, Long fileSize, String title, String createBy,
                             ChunkConfig config, List<String> chunks)
    {
        String url = attachmentService.requireStaticUrl(fileUrl);
        String name = requireSupportedName(fileName);
        ChunkOptions options = toOptions(config);
        requireStrategyForFile(name, options);
        // 先校验再插入：人工分片非法时不能留下孤儿文档行
        List<String> pieces = chunks == null ? null : validateManualChunks(chunks);
        KbDocument doc = new KbDocument();
        doc.setTitle(normalizeTitle(title, name));
        doc.setFileUrl(url);
        doc.setFileName(name.length() > 255 ? name.substring(name.length() - 255) : name);
        doc.setFileSize(fileSize == null ? 0L : fileSize);
        doc.setCharCount(0);
        doc.setChunkCount(0);
        doc.setChunkStrategy(options.strategy().name());
        doc.setChunkParams(options.paramsJson());
        doc.setStatus(KbDocument.PARSING);
        doc.setEnabled(1);
        doc.setCreateBy(createBy);
        try
        {
            documentMapper.insert(doc);
        }
        catch (DuplicateKeyException e)
        {
            throw new ServiceException("该文件已在知识库中，如需更新请先删除旧文档或点击重新分片");
        }
        if (pieces != null)
        {
            writeManualChunks(doc, pieces);
        }
        else
        {
            // insert 为自动提交，此时任务线程一定读得到这一行
            indexer.submit(doc.getId());
        }
        return doc;
    }

    // ---------------------------------------------------------------- 改名 / 启停

    /**
     * 改标题：标题进了分片前缀与向量，所以改名要重新分片才能让检索感知。
     * 但重新分片会覆盖人工修改——有人工修改的文档只改标题、不自动重切，返回提示说明。
     *
     * @return 给管理员的提示（null 表示已自动重新分片或无需处理）
     */
    public String rename(Long id, String title)
    {
        KbDocument doc = get(id);
        String newTitle = normalizeTitle(title, doc.getFileName());
        if (newTitle.equals(doc.getTitle()))
        {
            return null;
        }
        KbDocument update = new KbDocument();
        update.setId(id);
        update.setTitle(newTitle);
        documentMapper.updateById(update);
        if (!KbDocument.READY.equals(doc.getStatus()) && !KbDocument.FAILED.equals(doc.getStatus()))
        {
            return null;
        }
        if (doc.getEditedChunks() != null && doc.getEditedChunks() > 0)
        {
            return "已改名。该文档有 " + doc.getEditedChunks() + " 个分片被手工修改过，为避免覆盖没有自动重新分片——"
                    + "分片前缀里仍是旧标题，需要时请手动点「重新分片」";
        }
        startRechunk(id);
        return null;
    }

    /** 启用 / 停用：停用的文档立刻不再被检索，不删数据 */
    public void setEnabled(Long id, int enabled)
    {
        if (enabled != 0 && enabled != 1)
        {
            throw new ServiceException("enabled 只能是 0 或 1");
        }
        KbDocument doc = get(id);
        KbDocument update = new KbDocument();
        update.setId(id);
        update.setEnabled(enabled);
        documentMapper.updateById(update);
        if (enabled == 1 && KbDocument.READY.equals(doc.getStatus()))
        {
            vectorCache.loadDocument(id);
        }
        else
        {
            vectorCache.evictDocument(id);
        }
        searchService.invalidateContentCache();
    }

    // ---------------------------------------------------------------- 重新分片 / 重新向量化

    /**
     * 重新分片并（可选）更换策略。默认重新解析文件、覆盖全部分片——含人工修改的分片，所以有人工修改时要求 force。
     * {@code chunks} 非空 = 全屏工作台里编辑后的分片集合：不重新解析，按给定内容整体覆盖（同样要求 force 确认）。
     * 仅 READY / FAILED 可触发，处理中的拒绝。
     */
    public void rechunk(Long id, ChunkConfig config, List<String> chunks, boolean force)
    {
        KbDocument doc = get(id);
        ChunkOptions options = config == null ? ChunkOptions.fromStored(doc.getChunkStrategy(), doc.getChunkParams()) : toOptions(config);
        requireStrategyForFile(doc.getFileName(), options);
        requireNoUnconfirmedEdits(doc, force);
        // 校验先于抢占：非法参数不能把文档留在 PARSING 无人接手
        List<String> pieces = chunks == null ? null : validateManualChunks(chunks);
        if (documentMapper.claimForRebuild(id) == 0)
        {
            throw new ServiceException("文档正在索引中，请稍后再试");
        }
        documentMapper.updateChunkConfig(id, options.strategy().name(), options.paramsJson());
        if (pieces != null)
        {
            writeManualChunks(doc, pieces);
        }
        else
        {
            vectorCache.evictDocument(id);
            searchService.invalidateContentCache();
            indexer.submit(id);
        }
    }

    /** 沿用当前策略重新分片（失败重试、改名重建用）；FAILED 文档没有分片，不需要 force */
    public void rebuild(Long id, boolean force)
    {
        rechunk(id, null, null, force);
    }

    /**
     * 整体写入人工编辑过的分片集合（edited=1，enabled=1，向量暂空）。
     * 写入后交给 {@link KnowledgeIndexer#submitFinalize} 异步收尾：补 docx 图片识别并追加图片分片，
     * 再统一向量化（未启用向量模型则直接置 READY）——向量必须等图片分片追加完再算，否则会漏掉它们。
     * 状态机沿用既有条件 UPDATE：调用方已把文档置为 PARSING。
     */
    private void writeManualChunks(KbDocument doc, List<String> pieces)
    {
        try
        {
            chunkMapper.deleteByDocumentId(doc.getId());
            List<KbChunk> batch = new ArrayList<>(100);
            for (int i = 0; i < pieces.size(); i++)
            {
                KbChunk chunk = new KbChunk();
                chunk.setDocumentId(doc.getId());
                chunk.setSeq(i);
                chunk.setContent(pieces.get(i));
                chunk.setCharCount(pieces.get(i).length());
                chunk.setEnabled(1);
                chunk.setEdited(1);
                batch.add(chunk);
                if (batch.size() == 100)
                {
                    chunkMapper.insertManualBatch(batch);
                    batch = new ArrayList<>(100);
                }
            }
            if (!batch.isEmpty())
            {
                chunkMapper.insertManualBatch(batch);
            }
            int chars = pieces.stream().mapToInt(String::length).sum();
            documentMapper.updateCounts(doc.getId(), pieces.size(), chars);
            vectorCache.evictDocument(doc.getId());
            searchService.invalidateContentCache();
            indexer.submitFinalize(doc.getId());
        }
        catch (Exception e)
        {
            // 写库异常不能把文档留在 PARSING/EMBEDDING 无人接手：置失败等管理员重建
            documentMapper.markFailed(doc.getId(), e.getMessage() == null ? "写入人工分片失败" : e.getMessage());
            throw e instanceof ServiceException service ? service : new ServiceException("写入人工分片失败：" + e.getMessage());
        }
    }

    /** 校验全屏工作台提交的手工分片：去掉空白项后至少 1 块、每块不超展示上限、总数不超上限 */
    private static List<String> validateManualChunks(List<String> chunks)
    {
        List<String> cleaned = new ArrayList<>();
        for (String chunk : chunks)
        {
            String text = chunk == null ? "" : chunk.strip();
            if (!text.isEmpty())
            {
                cleaned.add(text);
            }
        }
        if (cleaned.isEmpty())
        {
            throw new ServiceException("分片列表为空：请至少保留一个分片");
        }
        if (cleaned.size() > ChunkKit.MAX_CHUNKS)
        {
            throw new ServiceException("分片数超过上限 " + ChunkKit.MAX_CHUNKS + "，请合并部分分片");
        }
        for (int i = 0; i < cleaned.size(); i++)
        {
            if (cleaned.get(i).length() > ChunkOptions.MAX_SIZE)
            {
                throw new ServiceException("第 " + (i + 1) + " 个分片 " + cleaned.get(i).length() + " 字，超过单块 "
                        + ChunkOptions.MAX_SIZE + " 字上限（AI 助手单片段展示上限），请拆成两块");
            }
        }
        return cleaned;
    }

    private void startRechunk(Long id)
    {
        KbDocument doc = documentMapper.selectById(id);
        if (doc != null && documentMapper.claimForRebuild(id) > 0)
        {
            vectorCache.evictDocument(id);
            searchService.invalidateContentCache();
            indexer.submit(id);
        }
    }

    private static void requireNoUnconfirmedEdits(KbDocument doc, boolean force)
    {
        if (!force && doc.getEditedChunks() != null && doc.getEditedChunks() > 0)
        {
            throw new ServiceException("该文档有 " + doc.getEditedChunks() + " 个分片被手工修改过，重新分片会全部覆盖。"
                    + "确认要重新分片请再次确认（force）；只想让向量跟上新的向量模型，请用「重新向量化」");
        }
    }

    /** 重新向量化单个文档：保留分片文本，只按当前向量模型重算向量。仅 READY 可触发 */
    public void reembed(Long id)
    {
        requireEmbeddingConfigured();
        get(id);
        if (documentMapper.claimForReembed(id) == 0)
        {
            throw new ServiceException("只有就绪的文档可以重新向量化（处理中请稍后，失败的请先「重新分片」）");
        }
        vectorCache.evictDocument(id);
        searchService.invalidateContentCache();
        indexer.submitReembed(id);
    }

    /**
     * 全量重新向量化（换向量模型/维度、或刚启用向量模型之后用）：就绪文档保留分片只重算向量，
     * 失败的文档（没有分片）重新分片重试；处理中的跳过。返回已提交个数。
     */
    public int reembedAll()
    {
        requireEmbeddingConfigured();
        vectorCache.invalidateAll();
        int submitted = 0;
        List<KbDocument> all = documentMapper.selectList(new LambdaQueryWrapper<KbDocument>()
                .select(KbDocument::getId, KbDocument::getStatus).in(KbDocument::getStatus, KbDocument.READY, KbDocument.FAILED));
        for (KbDocument doc : all)
        {
            if (KbDocument.READY.equals(doc.getStatus()))
            {
                if (documentMapper.claimForReembed(doc.getId()) > 0)
                {
                    indexer.submitReembed(doc.getId());
                    submitted++;
                }
            }
            else if (documentMapper.claimForRebuild(doc.getId()) > 0)
            {
                indexer.submit(doc.getId());
                submitted++;
            }
        }
        searchService.invalidateContentCache();
        return submitted;
    }

    private void requireEmbeddingConfigured()
    {
        if (!embeddingClient.isConfigured())
        {
            throw new ServiceException("当前没有启用的向量模型，无需向量化（到「AI助手→模型配置」新增并启用向量模型）");
        }
    }

    // ---------------------------------------------------------------- 删除与概况

    /** 删除文档：外键级联删除其全部分片，向量缓存同步剔除；上传的源文件留在文件服务里不动 */
    public void delete(Long id)
    {
        get(id);
        documentMapper.deleteById(id);
        vectorCache.evictDocument(id);
        searchService.invalidateContentCache();
    }

    /** 后台状态卡片：文档/块数量、向量缓存、向量/视觉模型状态、图片识别概况 */
    public Map<String, Object> stats()
    {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documentCount", documentMapper.selectCount(null));
        result.put("readyCount", documentMapper.selectCount(new LambdaQueryWrapper<KbDocument>().eq(KbDocument::getStatus, KbDocument.READY)));
        result.put("failedCount", documentMapper.selectCount(new LambdaQueryWrapper<KbDocument>().eq(KbDocument::getStatus, KbDocument.FAILED)));
        result.put("searchableChunks", chunkMapper.countSearchableChunks());
        result.put("vectorCached", vectorCache.size());
        result.put("embeddingConfigured", embeddingClient.isConfigured());
        result.put("embeddingAvailable", embeddingClient.isAvailable());
        result.put("embeddingDimensions", embeddingClient.dimensions());
        String signature = embeddingClient.signature();
        result.put("embeddingModel", signature);
        // 就绪文档里向量与当前模型不一致的个数（启用向量模型之前入库的 / 后来换了模型的），提示管理员重新向量化
        result.put("staleDocuments", signature == null ? 0L : chunkMapper.countDocumentsNotMatching(signature));
        long imageTotal = 0;
        long imageReady = 0;
        long imageFailed = 0;
        for (Map<String, Object> row : imageMapper.countByStatus())
        {
            long count = ((Number) row.get("cnt")).longValue();
            imageTotal += count;
            if (KbImage.READY.equals(row.get("status")))
            {
                imageReady = count;
            }
            else if (KbImage.FAILED.equals(row.get("status")))
            {
                imageFailed = count;
            }
        }
        result.put("imageTotal", imageTotal);
        result.put("imageReady", imageReady);
        result.put("imageFailed", imageFailed);
        result.put("visionConfigured", captioner.available());
        return result;
    }

    // ---------------------------------------------------------------- 工具

    private static String requireSupportedName(String fileName)
    {
        String name = fileName == null ? "" : fileName.trim();
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        if (!SUPPORTED_EXTENSIONS.contains(ext))
        {
            throw new ServiceException("知识库仅支持 txt / md / pdf / docx / doc / xlsx / xls 文件");
        }
        return name;
    }

    /** EXCEL 策略只对 Excel 文件有意义：入口报明确错误，不静默走成普通文本（索引侧另有防御回落） */
    private static void requireStrategyForFile(String fileName, ChunkOptions options)
    {
        if (options.strategy() == ChunkStrategy.EXCEL && !SpreadsheetChunkService.isSpreadsheet(fileName))
        {
            throw new ServiceException("「Excel 行分块」策略仅适用于 xlsx / xls 文件，请为该文件选择其他分片策略");
        }
    }

    private static String normalizeTitle(String title, String fileName)
    {
        String value = title == null ? "" : title.trim();
        if (value.isEmpty())
        {
            String name = fileName == null ? "" : fileName.trim();
            value = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
        }
        if (value.isEmpty())
        {
            throw new ServiceException("文档标题不能为空");
        }
        return value.length() > TITLE_MAX ? value.substring(0, TITLE_MAX) : value;
    }
}
