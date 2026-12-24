package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.common.core.event.PublicImageStored;
import org.springframework.context.ApplicationEventPublisher;

import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.knowledge.entity.KbChunk;
import com.lxq.cloud.module.ai.knowledge.entity.KbDocument;
import com.lxq.cloud.module.ai.knowledge.entity.KbImage;
import com.lxq.cloud.module.ai.knowledge.mapper.KbChunkMapper;
import com.lxq.cloud.module.ai.knowledge.mapper.KbDocumentMapper;
import com.lxq.cloud.module.ai.knowledge.mapper.KbImageMapper;
import com.lxq.cloud.module.ai.knowledge.util.ChunkKit;
import com.lxq.cloud.module.ai.knowledge.util.ChunkOptions;
import com.lxq.cloud.module.ai.knowledge.util.VectorCodec;
import com.lxq.cloud.module.ai.service.AiAttachmentService;
import com.lxq.cloud.module.ai.service.AiAttachmentService.ExtractedImage;
import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 知识库异步索引：解析 → 分块 → （可选）向量化 → 事务内落库并置 READY。
 *
 * <p>任何一步失败都把文档置 FAILED 并写 error_msg（可在后台看到原因、点"重建索引"重试）；
 * 向量化失败不静默降级为纯关键词——否则同一份知识库会出现"部分文档有向量、部分没有"的不可见状态。
 * 状态推进全部用条件 UPDATE：解析期间文档被删除或被抢占时，写回返回 0 行，整个落库事务回滚。</p>
 *
 * <p><b>图片管线（2026-11-15）</b>：docx 内嵌位图提取落盘 /statics/kb/ 下（kb_image 行随识别进度逐张自动提交），
 * 视觉模型生成中文描述后组装成图片分片（image_id 关联）追加在文本分片之后，参与关键词与向量检索。
 * 图片是附属内容：提取/识别失败不连累正文索引（逐张记 FAILED + error_msg，重新分片可重试）；
 * 未启用视觉模型时图片只入库不识别。content_hash 命中的旧图复用已生成的描述，不重复调视觉模型。</p>
 *
 * <p><b>手工分片收尾</b>（{@link #submitFinalize}）：全屏工作台提交的人工分片落库后，
 * 由 {@link #finalizeManual} 补图片识别、追加图片分片，再统一向量化（或直接就绪）——
 * 向量化必须与图片追加在同一任务里完成，否则并行的重新向量化会漏掉新插入的图片分片。</p>
 *
 * @author lxq
 */
@Service
public class KnowledgeIndexer
{
    private static final Logger log = LoggerFactory.getLogger(KnowledgeIndexer.class);

    private static final int INSERT_BATCH = 100;

    private static final int ERROR_MAX = 480;

    /** 图片识别连续失败达到该次数后中止该文档剩余图片（视觉端点大概率已不可用） */
    private static final int CAPTION_ABORT_THRESHOLD = 3;

    private final KbDocumentMapper documentMapper;

    private final KbChunkMapper chunkMapper;

    private final KbImageMapper imageMapper;

    private final AiAttachmentService attachmentService;

    private final EmbeddingClient embeddingClient;

    private final KbImageCaptioner captioner;

    private final KnowledgeVectorCache vectorCache;

    private final KnowledgeSearchService searchService;

    private final SpreadsheetChunkService spreadsheetChunkService;

    private final AiProperties properties;

    private final ThreadPoolTaskExecutor executor;

    private final TransactionTemplate transactionTemplate;

    /** 文件服务存储根目录（图片落盘 kb/ 子目录，经 /statics/kb/** 匿名访问） */
    private final String uploadRoot;
    private final ApplicationEventPublisher events;

    public KnowledgeIndexer(KbDocumentMapper documentMapper, KbChunkMapper chunkMapper, KbImageMapper imageMapper,
                            AiAttachmentService attachmentService, EmbeddingClient embeddingClient,
                            KbImageCaptioner captioner, KnowledgeVectorCache vectorCache,
                            KnowledgeSearchService searchService, SpreadsheetChunkService spreadsheetChunkService,
                            AiProperties properties,
                            @Qualifier("kbIndexExecutor") ThreadPoolTaskExecutor executor,
                            @Qualifier("aiTransactionManager") PlatformTransactionManager transactionManager,
                            @Value("${file.path}") String uploadRoot, ApplicationEventPublisher events)
    {
        this.documentMapper = documentMapper;
        this.events = events;
        this.chunkMapper = chunkMapper;
        this.imageMapper = imageMapper;
        this.attachmentService = attachmentService;
        this.embeddingClient = embeddingClient;
        this.captioner = captioner;
        this.vectorCache = vectorCache;
        this.searchService = searchService;
        this.spreadsheetChunkService = spreadsheetChunkService;
        this.properties = properties;
        this.executor = executor;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.uploadRoot = uploadRoot;
    }

    /** 上次进程退出时遗留的处理中文档没人接手了，启动即置失败等待重建 */
    @EventListener(ApplicationReadyEvent.class)
    public void failInterruptedOnStartup()
    {
        int count = documentMapper.failInterrupted();
        if (count > 0)
        {
            log.warn("[知识库] 启动时发现 {} 个索引中断的文档，已置为失败待重建", count);
        }
    }

    /** 文档已进入 PARSING（调用方已提交事务）后提交索引任务；队列满则立刻标失败 */
    public void submit(long documentId)
    {
        try
        {
            executor.execute(() -> index(documentId));
        }
        catch (TaskRejectedException e)
        {
            documentMapper.markFailed(documentId, "索引队列已满，请稍后点击重建索引");
        }
    }

    /** 同步执行索引（线程池调用；测试可直接调） */
    void index(long documentId)
    {
        KbDocument doc = documentMapper.selectById(documentId);
        if (doc == null || !KbDocument.PARSING.equals(doc.getStatus()))
        {
            return;
        }
        try
        {
            String text = attachmentService.extractFullText(doc.getFileUrl(), doc.getFileName());
            boolean markdown = doc.getFileName() != null && doc.getFileName().toLowerCase(Locale.ROOT).endsWith(".md");
            // 沿用文档登记/重新分片时选定的策略与参数（早期入库、无配置的文档回落为段落合并默认值）
            ChunkOptions options = ChunkOptions.fromStored(doc.getChunkStrategy(), doc.getChunkParams());
            // Excel 文件经 SpreadsheetChunkService 分派（EXCEL 策略=行分块，其他策略=表格 Markdown 走通用切法）
            List<String> pieces = text.isBlank() ? List.of()
                    : spreadsheetChunkService.chunk(doc.getFileUrl(), doc.getFileName(), doc.getTitle(), text, markdown, options);
            // 图片管线（附属内容：内部逐张容错，失败不连累正文索引）
            ImagePipelineResult images = runImagePipeline(doc);
            List<KbChunk> imageChunks = buildImageChunks(doc, options, pieces.size(), images);
            if (pieces.isEmpty() && imageChunks.isEmpty())
            {
                throw new ServiceException("未解析出任何文本，也没有识别出可用的图片"
                        + "（扫描版 PDF / 纯图片文档需先做文字识别或启用视觉模型）");
            }
            // 向量化覆盖文本块与图片块（描述即图片块的检索正文）
            List<String> embedPieces = new ArrayList<>(pieces.size() + imageChunks.size());
            embedPieces.addAll(pieces);
            imageChunks.forEach(chunk -> embedPieces.add(chunk.getContent()));
            List<float[]> vectors = null;
            // 签名在向量化之前取定：向量化期间管理员若切换了模型，这批向量仍按生成它的模型签名入库，
            // 之后会被识别为过期而提示重建，而不是被误当成新模型的向量
            String signature = embeddingClient.signature();
            if (signature != null)
            {
                if (documentMapper.toEmbedding(documentId) == 0)
                {
                    return;
                }
                vectors = embeddingClient.embedBatch(embedPieces);
            }
            persist(doc, text.length(), pieces, imageChunks, vectors, signature, images.keepIds());
            vectorCache.loadDocument(documentId);
            // 知识库从空变非空时让对话门控立刻感知，否则首份文档上传后最多 30 秒内助手仍不会检索
            searchService.invalidateContentCache();
            log.info("[知识库] 文档「{}」索引完成：{} 字 → {} 块（{}）{}{}", doc.getTitle(), text.length(),
                    pieces.size() + imageChunks.size(), options.strategy(),
                    vectors == null ? "（仅关键词）" : "（含向量）",
                    imageChunks.isEmpty() ? "" : "，图片 " + imageChunks.size() + " 块");
        }
        catch (Exception e)
        {
            String message = describe(e);
            if (e instanceof ServiceException || e instanceof EmbeddingClient.EmbeddingException
                    || e instanceof IllegalStateException)
            {
                // 文件本身/外部服务导致的预期失败：一行告警足够，原因已落库
                log.warn("[知识库] 文档「{}」(id={}) 索引失败：{}", doc.getTitle(), documentId, message);
            }
            else
            {
                log.error("[知识库] 文档「{}」(id={}) 索引失败：{}", doc.getTitle(), documentId, message, e);
            }
            documentMapper.markFailed(documentId, message);
        }
    }

    /** 重新向量化：文档已被抢占为 EMBEDDING 后提交（调用方保证）；队列满则立刻把状态放回并记原因 */
    public void submitReembed(long documentId)
    {
        try
        {
            executor.execute(() -> reembed(documentId));
        }
        catch (TaskRejectedException e)
        {
            documentMapper.markReembedFailed(documentId, "索引队列已满，请稍后再试");
        }
    }

    /**
     * 重新向量化：<b>保留现有分片文本（含手工修改）</b>，只按当前启用的向量模型重新生成全部分片的向量——
     * 换向量模型/维度、或向量模型启用之前入库的文档用它补齐，不重新解析文件、不改分片。
     * 失败时文档回到 READY（分片还在，仍可被关键词检索），原因写进 error_msg 让后台看见。
     */
    void reembed(long documentId)
    {
        KbDocument doc = documentMapper.selectById(documentId);
        if (doc == null || !KbDocument.EMBEDDING.equals(doc.getStatus()))
        {
            return;
        }
        try
        {
            String signature = embeddingClient.signature();
            if (signature == null)
            {
                throw new ServiceException("未启用向量模型");
            }
            List<KbChunk> chunks = chunkMapper.selectContentsByDocument(documentId);
            List<float[]> vectors = chunks.isEmpty() ? List.of()
                    : embeddingClient.embedBatch(chunks.stream().map(KbChunk::getContent).toList());
            transactionTemplate.executeWithoutResult(status ->
            {
                for (int i = 0; i < chunks.size(); i++)
                {
                    chunkMapper.updateEmbedding(chunks.get(i).getId(), VectorCodec.encode(vectors.get(i)),
                            vectors.get(i).length, signature);
                }
                if (documentMapper.markReembedded(documentId) == 0)
                {
                    throw new ServiceException("文档在重新向量化过程中已被删除或状态变更");
                }
            });
            vectorCache.loadDocument(documentId);
            searchService.invalidateContentCache();
            log.info("[知识库] 文档「{}」重新向量化完成：{} 块（{}）", doc.getTitle(), chunks.size(), signature);
        }
        catch (Exception e)
        {
            String message = "重新向量化失败：" + describe(e) + "（分片仍可被关键词检索，修复后可重试）";
            log.warn("[知识库] 文档「{}」(id={}) 重新向量化失败：{}", doc.getTitle(), documentId, describe(e));
            documentMapper.markReembedFailed(documentId, message.length() > 500 ? message.substring(0, 500) : message);
        }
    }

    // ---------------------------------------------------------------- 手工分片收尾（全屏工作台提交后）

    /** 手工分片已写入（文档处于 PARSING）后提交收尾任务；队列满则跳过图片与向量、直接就绪并记原因 */
    public void submitFinalize(long documentId)
    {
        try
        {
            executor.execute(() -> finalizeManual(documentId));
        }
        catch (TaskRejectedException e)
        {
            documentMapper.markReadyWithNote(documentId, "索引队列已满，本次未补图片识别与向量化（分片仍可被关键词检索），"
                    + "需要时请点「重新向量化」");
        }
    }

    /**
     * 手工分片收尾：补图片识别并追加图片分片（排在人工分片之后），再统一向量化（未启用向量模型则直接就绪）。
     * 图片管线整体失败只记日志不阻断——人工文本分片已落库，必须把文档推到 READY/EMBEDDING 终态，
     * 否则会永远停在 PARSING 无人接手。
     */
    void finalizeManual(long documentId)
    {
        KbDocument doc = documentMapper.selectById(documentId);
        if (doc == null || !KbDocument.PARSING.equals(doc.getStatus()))
        {
            return;
        }
        try
        {
            ImagePipelineResult images = runImagePipeline(doc);
            appendImageChunks(doc, images);
        }
        catch (Exception e)
        {
            // 图片是附属内容：收尾绝不能因此失败（人工分片已入库）
            log.warn("[知识库] 文档「{}」(id={}) 图片收尾失败，跳过图片分片：{}", doc.getTitle(), documentId, describe(e));
        }
        // 计数先按现状刷新（图片块计入），再走向量化/就绪
        Map<String, Object> counts = chunkMapper.countAndChars(documentId);
        int chunkCount = ((Number) counts.get("cnt")).intValue();
        int charCount = ((Number) counts.get("chars")).intValue();
        documentMapper.updateCounts(documentId, chunkCount, charCount);
        String signature = embeddingClient.signature();
        if (signature == null)
        {
            if (documentMapper.markReady(documentId, charCount, chunkCount) > 0)
            {
                vectorCache.loadDocument(documentId);
                searchService.invalidateContentCache();
            }
            return;
        }
        if (documentMapper.toEmbedding(documentId) == 0)
        {
            return;
        }
        try
        {
            List<KbChunk> chunks = chunkMapper.selectContentsByDocument(documentId);
            List<float[]> vectors = chunks.isEmpty() ? List.of()
                    : embeddingClient.embedBatch(chunks.stream().map(KbChunk::getContent).toList());
            transactionTemplate.executeWithoutResult(status ->
            {
                for (int i = 0; i < chunks.size(); i++)
                {
                    chunkMapper.updateEmbedding(chunks.get(i).getId(), VectorCodec.encode(vectors.get(i)),
                            vectors.get(i).length, signature);
                }
                if (documentMapper.markReembedded(documentId) == 0)
                {
                    throw new ServiceException("文档在向量化过程中已被删除或状态变更");
                }
            });
            vectorCache.loadDocument(documentId);
            searchService.invalidateContentCache();
            log.info("[知识库] 文档「{}」手工分片收尾完成：{} 块（{}）", doc.getTitle(), chunkCount, signature);
        }
        catch (Exception e)
        {
            String message = "向量化失败：" + describe(e) + "（分片仍可被关键词检索，修复后可点「重新向量化」重试）";
            log.warn("[知识库] 文档「{}」(id={}) 手工分片收尾向量化失败：{}", doc.getTitle(), documentId, describe(e));
            documentMapper.markReembedFailed(documentId, message.length() > 500 ? message.substring(0, 500) : message);
        }
    }

    // ---------------------------------------------------------------- 图片管线

    /** 一张图片的索引产物：已落库的行 + 识别出的描述（null = 未识别，不生成分片） */
    private record IndexedImage(KbImage row, String description)
    {
    }

    /** 图片管线产物：识别出描述的图片（生成分片用）+ 本轮全部保留的图片行 ID（persist 清理未命中旧行用） */
    private record ImagePipelineResult(List<IndexedImage> images, Set<Long> keepIds)
    {
    }

    /**
     * 提取 docx 内嵌图片 → 落盘并插 kb_image 行（PENDING）→ 逐张识别（hash 命中且已识别的直接复用）。
     * 行随识别进度逐张自动提交；任何一步失败都只影响当张（记 FAILED + error_msg），
     * 连续 {@value #CAPTION_ABORT_THRESHOLD} 次识别失败则中止剩余图片。整个方法不往外抛异常。
     */
    private ImagePipelineResult runImagePipeline(KbDocument doc)
    {
        List<ExtractedImage> extracted;
        try
        {
            extracted = attachmentService.extractImages(doc.getFileUrl(), doc.getFileName());
        }
        catch (Exception e)
        {
            log.warn("[知识库] 文档「{}」(id={}) 图片提取失败，跳过图片索引：{}", doc.getTitle(), doc.getId(), describe(e));
            return new ImagePipelineResult(List.of(), Set.of());
        }
        if (extracted.isEmpty())
        {
            return new ImagePipelineResult(List.of(), Set.of());
        }
        int maxPerDoc = properties.getKnowledge().getImageMaxPerDoc();
        if (extracted.size() > maxPerDoc)
        {
            log.warn("[知识库] 文档「{}」含 {} 张图片，超出单文档上限 {}，只处理前 {} 张",
                    doc.getTitle(), extracted.size(), maxPerDoc, maxPerDoc);
            extracted = extracted.subList(0, maxPerDoc);
        }
        // 已有行按 hash 索引：命中的保留复用，未命中的在 persist 里统一删除
        Map<String, KbImage> existing = imageMapper.selectByDocument(doc.getId()).stream()
                .collect(Collectors.toMap(KbImage::getContentHash, Function.identity(), (a, b) -> a));
        boolean hasVision = captioner.available();
        long maxBytes = properties.getKnowledge().getImageMaxBytes();
        List<IndexedImage> described = new ArrayList<>();
        Set<Long> keepIds = new HashSet<>();
        // 同一文档里内容相同的图片（word/media 可能存了多份一样的部件）只入库一次
        Set<String> seenHashes = new HashSet<>();
        int consecutiveFailures = 0;
        boolean aborted = false;
        for (ExtractedImage image : extracted)
        {
            String hash = sha256(image.data());
            if (!seenHashes.add(hash))
            {
                continue;
            }
            KbImage row = existing.remove(hash);
            if (row == null)
            {
                row = insertImageRow(doc, image, hash);
                if (row == null)
                {
                    continue;
                }
            }
            keepIds.add(row.getId());
            // 之前识别过的（READY 且有描述）：直接复用，不重复调视觉模型
            if (KbImage.READY.equals(row.getStatus()) && row.getDescription() != null && !row.getDescription().isBlank())
            {
                described.add(new IndexedImage(row, row.getDescription()));
                continue;
            }
            if (aborted)
            {
                imageMapper.markFailed(row.getId(), "同文档前序图片连续识别失败，本张已跳过（重新分片可重试）");
                continue;
            }
            if (!hasVision)
            {
                imageMapper.markFailed(row.getId(), "未启用视觉模型，仅存储未识别（到「AI助手 → 模型配置」启用视觉模型后点重新分片即可补齐）");
                continue;
            }
            if (image.data().length > maxBytes)
            {
                imageMapper.markFailed(row.getId(), "图片 " + (image.data().length / 1024 / 1024) + "MB 超过识别上限 "
                        + (maxBytes / 1024 / 1024) + "MB，仅存储未识别");
                continue;
            }
            try
            {
                String description = captioner.caption(image.data(), image.mime(), doc.getTitle(), image.fileName());
                imageMapper.markReady(row.getId(), description);
                row.setDescription(description);
                row.setStatus(KbImage.READY);
                described.add(new IndexedImage(row, description));
                consecutiveFailures = 0;
            }
            catch (Exception e)
            {
                String message = describe(e);
                imageMapper.markFailed(row.getId(), message);
                log.warn("[知识库] 文档「{}」图片「{}」识别失败：{}", doc.getTitle(), image.fileName(), message);
                if (++consecutiveFailures >= CAPTION_ABORT_THRESHOLD)
                {
                    aborted = true;
                    log.warn("[知识库] 文档「{}」图片连续 {} 次识别失败，中止剩余图片（视觉端点大概率不可用）",
                            doc.getTitle(), CAPTION_ABORT_THRESHOLD);
                }
            }
        }
        return new ImagePipelineResult(described, keepIds);
    }

    /** 落盘并插入一条 PENDING 图片行；失败返回 null（当张跳过，不影响其他图片） */
    private KbImage insertImageRow(KbDocument doc, ExtractedImage image, String hash)
    {
        try
        {
            KbImage row = new KbImage();
            row.setDocumentId(doc.getId());
            row.setFileUrl(saveImageFile(image.data(), image.mime()));
            row.setFileName(image.fileName().length() > 255 ? image.fileName().substring(0, 255) : image.fileName());
            row.setMime(image.mime());
            row.setSizeBytes((long) image.data().length);
            row.setContentHash(hash);
            row.setStatus(KbImage.PENDING);
            imageMapper.insert(row);
            return row;
        }
        catch (Exception e)
        {
            log.warn("[知识库] 文档「{}」图片「{}」落盘/入库失败，跳过：{}", doc.getTitle(), image.fileName(), describe(e));
            return null;
        }
    }

    /** 图片写入文件服务根目录的 kb/ 子目录，返回 /statics/kb/ 相对地址（匿名可访问） */
    private String saveImageFile(byte[] data, String mime) throws IOException
    {
        String ext = switch (mime)
        {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpg";
            case "image/gif" -> "gif";
            case "image/bmp" -> "bmp";
            case "image/webp" -> "webp";
            default -> "bin";
        };
        String name = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path dir = Path.of(uploadRoot, "kb");
        Files.createDirectories(dir);
        Files.write(dir.resolve(name), data);
        events.publishEvent(new PublicImageStored(dir.resolve(name)));
        return "/statics/kb/" + name;
    }

    private static String sha256(byte[] data)
    {
        try
        {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException("JVM 缺少 SHA-256 实现", e);
        }
    }

    /** 自动索引路径：把识别出描述的图片组装成分片，追加在文本块之后（无向量，向量随整批统一生成） */
    private List<KbChunk> buildImageChunks(KbDocument doc, ChunkOptions options, int textPieces, ImagePipelineResult images)
    {
        List<KbChunk> chunks = new ArrayList<>(images.images().size());
        int seq = textPieces;
        for (IndexedImage image : images.images())
        {
            if (seq >= ChunkKit.MAX_CHUNKS)
            {
                log.warn("[知识库] 文档「{}」分片数已达上限，剩余 {} 张图片不生成分片", doc.getTitle(),
                        images.images().size() - chunks.size());
                break;
            }
            KbChunk chunk = new KbChunk();
            chunk.setDocumentId(doc.getId());
            chunk.setSeq(seq++);
            chunk.setContent(imageChunkContent(doc.getTitle(), options, chunks.size() + 1, image.description()));
            chunk.setCharCount(chunk.getContent().length());
            chunk.setEnabled(1);
            chunk.setImageId(image.row().getId());
            chunks.add(chunk);
        }
        return chunks;
    }

    /** 手工分片收尾路径：图片分片追加在人工分片之后（无向量，随后统一向量化） */
    private void appendImageChunks(KbDocument doc, ImagePipelineResult images)
    {
        if (images.images().isEmpty())
        {
            return;
        }
        // 沿用文档登记时的策略只为取前缀开关（图片分片正文不参与重切）
        ChunkOptions options = ChunkOptions.fromStored(doc.getChunkStrategy(), doc.getChunkParams());
        int seq = chunkMapper.maxSeq(doc.getId()) + 1;
        List<KbChunk> batch = new ArrayList<>(INSERT_BATCH);
        for (IndexedImage image : images.images())
        {
            if (seq >= ChunkKit.MAX_CHUNKS)
            {
                log.warn("[知识库] 文档「{}」分片数已达上限，剩余图片不追加", doc.getTitle());
                break;
            }
            KbChunk chunk = new KbChunk();
            chunk.setDocumentId(doc.getId());
            chunk.setSeq(seq++);
            chunk.setContent(imageChunkContent(doc.getTitle(), options, batch.size() + 1, image.description()));
            chunk.setCharCount(chunk.getContent().length());
            chunk.setEnabled(1);
            chunk.setImageId(image.row().getId());
            batch.add(chunk);
            if (batch.size() == INSERT_BATCH)
            {
                chunkMapper.insertBatch(batch);
                batch = new ArrayList<>(INSERT_BATCH);
            }
        }
        if (!batch.isEmpty())
        {
            chunkMapper.insertBatch(batch);
        }
        log.info("[知识库] 文档「{}」追加图片分片 {} 块", doc.getTitle(), images.images().size());
    }

    /**
     * 图片分片正文：【标题 · 附图N】前缀（按文档的前缀开关，标题词因此可被检索）+ 识别描述。
     * 整块不超过单块展示上限（{@link ChunkOptions#MAX_SIZE}，AI 助手单片段展示上限）——
     * 不按分片长度截：图片描述是原子单元，截到 200 字会丢关键信息，而展示上限只认 800。
     */
    static String imageChunkContent(String title, ChunkOptions options, int index, String description)
    {
        String prefix = options.prefix()
                ? "【" + ChunkKit.trimPath(title, options.pathMax()) + " · 附图" + index + "】\n" : "";
        String content = prefix + description.strip();
        if (content.length() > ChunkOptions.MAX_SIZE)
        {
            // 截到 799 再补省略号：整块（含省略号）不超过展示上限 800
            int end = ChunkOptions.MAX_SIZE - 1;
            if (Character.isHighSurrogate(content.charAt(end - 1)))
            {
                end--;
            }
            content = content.substring(0, end) + "…";
        }
        return content;
    }

    // ---------------------------------------------------------------- 落库

    private void persist(KbDocument doc, int textCharCount, List<String> pieces, List<KbChunk> imageChunks,
                         List<float[]> vectors, String signature, Set<Long> keepImageIds)
    {
        int dim = vectors == null ? 0 : vectors.get(0).length;
        int imageChars = imageChunks.stream().mapToInt(KbChunk::getCharCount).sum();
        transactionTemplate.executeWithoutResult(status ->
        {
            chunkMapper.deleteByDocumentId(doc.getId());
            // 不再被本轮提取命中的旧图片行在此清理（其引用分片已删，FK 不冲突）
            imageMapper.deleteByDocumentIdExcept(doc.getId(), keepImageIds);
            List<KbChunk> batch = new ArrayList<>(INSERT_BATCH);
            for (int i = 0; i < pieces.size(); i++)
            {
                KbChunk chunk = new KbChunk();
                chunk.setDocumentId(doc.getId());
                chunk.setSeq(i);
                chunk.setContent(pieces.get(i));
                chunk.setCharCount(pieces.get(i).length());
                if (vectors != null)
                {
                    chunk.setEmbedding(VectorCodec.encode(vectors.get(i)));
                    chunk.setEmbeddingDim(dim);
                    chunk.setEmbeddingModel(signature);
                }
                batch.add(chunk);
                if (batch.size() == INSERT_BATCH)
                {
                    chunkMapper.insertBatch(batch);
                    batch = new ArrayList<>(INSERT_BATCH);
                }
            }
            for (int i = 0; i < imageChunks.size(); i++)
            {
                KbChunk imageChunk = imageChunks.get(i);
                if (vectors != null)
                {
                    // 向量列表顺序 = 文本块在前、图片块在后
                    imageChunk.setEmbedding(VectorCodec.encode(vectors.get(pieces.size() + i)));
                    imageChunk.setEmbeddingDim(dim);
                    imageChunk.setEmbeddingModel(signature);
                }
                batch.add(imageChunk);
                if (batch.size() == INSERT_BATCH)
                {
                    chunkMapper.insertBatch(batch);
                    batch = new ArrayList<>(INSERT_BATCH);
                }
            }
            if (!batch.isEmpty())
            {
                chunkMapper.insertBatch(batch);
            }
            if (documentMapper.markReady(doc.getId(), textCharCount + imageChars, pieces.size() + imageChunks.size()) == 0)
            {
                // 解析期间被删除或状态被改：整事务回滚，不写孤儿块
                throw new ServiceException("文档在索引过程中已被删除或状态变更");
            }
        });
    }

    private static String describe(Exception e)
    {
        String message = e.getMessage();
        if (message == null || message.isBlank())
        {
            message = e.getClass().getSimpleName();
        }
        message = message.replaceAll("\\s+", " ");
        return message.length() > ERROR_MAX ? message.substring(0, ERROR_MAX) + "…" : message;
    }
}
