package com.lxq.cloud.module.ai.knowledge.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.ai.knowledge.entity.KbDocument;
import com.lxq.cloud.module.ai.knowledge.service.KnowledgeChunkService;
import com.lxq.cloud.module.ai.knowledge.service.KnowledgeDocumentService;
import com.lxq.cloud.module.ai.knowledge.service.KnowledgeDocumentService.ChunkConfig;
import com.lxq.cloud.module.ai.knowledge.service.KnowledgeSearchService;
import com.lxq.cloud.module.ai.knowledge.vo.KbChunkHit;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.web.controller.BaseController;
import com.lxq.common.core.web.page.TableDataInfo;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresPermissions;
import com.lxq.common.security.utils.SecurityUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 知识库后台管理（URL：/ai/knowledge/admin/**，权限 kb:doc:*，菜单挂 2040 AI助手）。
 *
 * <p>文件先经平台文件服务上传拿到 /statics/ 地址，再来这里登记：登记即返回（PARSING），
 * 解析/分片/向量化在后台线程异步进行，前端轮询列表看状态。登记前可用 {@code /chunk-preview} 试切看效果。
 * 分片的查看与人工编辑走 {@code /documents/{id}/chunks} 与 {@code /chunks/{chunkId}}，权限复用 kb:doc:list/edit。</p>
 *
 * @author lxq
 */
@RestController
@RequestMapping("/knowledge/admin")
public class KnowledgeAdminController extends BaseController
{
    private final KnowledgeDocumentService documentService;

    private final KnowledgeChunkService chunkService;

    private final KnowledgeSearchService searchService;

    public KnowledgeAdminController(KnowledgeDocumentService documentService, KnowledgeChunkService chunkService,
                                    KnowledgeSearchService searchService)
    {
        this.documentService = documentService;
        this.chunkService = chunkService;
        this.searchService = searchService;
    }

    /** 文档登记请求；chunk 为空 = 默认策略（段落合并）；chunks 非空 = 全屏工作台编辑后的分片集合，跳过自动分片 */
    public record CreateRequest(String fileUrl, String fileName, Long fileSize, String title, ChunkConfig chunk, List<String> chunks)
    {
    }

    /** 分片预览请求（文件须已上传到文件服务）；full=true 为全屏工作台取数：全部分片 + 原文文本 */
    public record PreviewRequest(String fileUrl, String fileName, String title, ChunkConfig chunk, Boolean full)
    {
    }

    /** 重新分片请求：chunk 为空沿用文档当前策略；有人工修改的分片时必须 force=true 才会覆盖；chunks 非空 = 工作台编辑后的分片整体覆盖 */
    public record RechunkRequest(ChunkConfig chunk, List<String> chunks, Boolean force)
    {
    }


    public record RenameRequest(String title)
    {
    }

    public record ChunkContentRequest(String content)
    {
    }

    // ---------------------------------------------------------------- 文档

    @RequiresPermissions("kb:doc:list")
    @GetMapping("/documents")
    public TableDataInfo list(@RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
                              @RequestParam(value = "pageSize", defaultValue = "10") int pageSize,
                              @RequestParam(value = "title", required = false) String title,
                              @RequestParam(value = "status", required = false) String status,
                              @RequestParam(value = "enabled", required = false) Integer enabled)
    {
        Page<KbDocument> page = documentService.page(pageNum, pageSize, title, status, enabled);
        TableDataInfo table = new TableDataInfo();
        table.setRows(page.getRecords());
        table.setTotal(page.getTotal());
        return table;
    }

    @RequiresPermissions("kb:doc:list")
    @GetMapping("/documents/{id}")
    public R get(@PathVariable("id") Long id)
    {
        return R.ok(documentService.get(id));
    }

    @RequiresPermissions("kb:doc:list")
    @GetMapping("/stats")
    public R stats()
    {
        return R.ok(documentService.stats());
    }

    /** 分片策略目录：名称/说明/用到的参数/默认值，前端据此渲染选择表单 */
    @RequiresPermissions("kb:doc:list")
    @GetMapping("/chunk-strategies")
    public R strategies()
    {
        return R.ok(documentService.strategies());
    }

    /** 检索测试：返回融合后的命中块与实际生效的检索模式（hybrid / keyword / keyword-degraded） */
    @RequiresPermissions("kb:doc:list")
    @GetMapping("/search")
    public R search(@RequestParam("query") String query,
                    @RequestParam(value = "topK", defaultValue = "6") int topK)
    {
        if (query == null || query.isBlank())
        {
            throw new ServiceException("检索内容不能为空");
        }
        KnowledgeSearchService.SearchResult result = searchService.search(query.trim(), topK);
        List<KbChunkHit> hits = result.hits();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mode", result.mode());
        body.put("hits", hits);
        return R.ok(body);
    }

    /** 分片预览：不入库，按选定策略试切；full=true 返回全部分片与原文（全屏工作台用） */
    @RequiresPermissions("kb:doc:add")
    @PostMapping("/chunk-preview")
    public R preview(@RequestBody PreviewRequest request)
    {
        return R.ok(documentService.preview(request.fileUrl(), request.fileName(), request.title(), request.chunk(),
                Boolean.TRUE.equals(request.full())));
    }

    /** 全屏分片工作台左栏：按需重新解析源文件返回原文（超长截断并标记） */
    @RequiresPermissions("kb:doc:list")
    @GetMapping("/documents/{id}/text")
    public R text(@PathVariable("id") Long id)
    {
        return R.ok(documentService.sourceText(id));
    }

    @RequiresPermissions("kb:doc:add")
    @Log(title = "AI知识库", businessType = BusinessType.INSERT)
    @PostMapping("/documents")
    public R add(@RequestBody CreateRequest request)
    {
        return R.ok(documentService.create(request.fileUrl(), request.fileName(), request.fileSize(),
                request.title(), SecurityUtils.getUsername(), request.chunk(), request.chunks()));
    }

    /** 改标题；返回的 data 非空时是给管理员的提示（如有人工修改的分片所以没有自动重新分片） */
    @RequiresPermissions("kb:doc:edit")
    @Log(title = "AI知识库", businessType = BusinessType.UPDATE)
    @PutMapping("/documents/{id}/title")
    public R rename(@PathVariable("id") Long id, @RequestBody RenameRequest request)
    {
        return R.ok(documentService.rename(id, request.title()));
    }

    @RequiresPermissions("kb:doc:edit")
    @Log(title = "AI知识库", businessType = BusinessType.UPDATE)
    @PutMapping("/documents/{id}/enabled/{enabled}")
    public R setEnabled(@PathVariable("id") Long id, @PathVariable("enabled") int enabled)
    {
        documentService.setEnabled(id, enabled);
        return R.ok();
    }

    /** 重新分片（可更换策略）：重新解析文件覆盖全部分片，有人工修改的分片时需 force=true */
    @RequiresPermissions("kb:doc:rebuild")
    @Log(title = "AI知识库", businessType = BusinessType.UPDATE)
    @PostMapping("/documents/{id}/rechunk")
    public R rechunk(@PathVariable("id") Long id, @RequestBody(required = false) RechunkRequest request)
    {
        documentService.rechunk(id, request == null ? null : request.chunk(), request == null ? null : request.chunks(),
                request != null && Boolean.TRUE.equals(request.force()));
        return R.ok();
    }

    /** 沿用当前策略重新分片（失败重试）；有人工修改的分片时需 force=true */
    @RequiresPermissions("kb:doc:rebuild")
    @Log(title = "AI知识库", businessType = BusinessType.UPDATE)
    @PostMapping("/documents/{id}/rebuild")
    public R rebuild(@PathVariable("id") Long id, @RequestParam(value = "force", defaultValue = "false") boolean force)
    {
        documentService.rebuild(id, force);
        return R.ok();
    }

    /** 重新向量化：保留分片文本（含人工修改），只按当前向量模型重算向量 */
    @RequiresPermissions("kb:doc:rebuild")
    @Log(title = "AI知识库", businessType = BusinessType.UPDATE)
    @PostMapping("/documents/{id}/reembed")
    public R reembed(@PathVariable("id") Long id)
    {
        documentService.reembed(id);
        return R.ok();
    }

    /** 全量重新向量化（换向量模型/维度后）：就绪文档保留分片只重算向量，失败文档重新分片；返回已提交个数 */
    @RequiresPermissions("kb:doc:rebuild")
    @Log(title = "AI知识库", businessType = BusinessType.UPDATE)
    @PostMapping("/rebuild-all")
    public R rebuildAll()
    {
        return R.ok(documentService.reembedAll());
    }

    @RequiresPermissions("kb:doc:remove")
    @Log(title = "AI知识库", businessType = BusinessType.DELETE)
    @DeleteMapping("/documents/{id}")
    public R remove(@PathVariable("id") Long id)
    {
        documentService.delete(id);
        return R.ok();
    }

    // ---------------------------------------------------------------- 分片

    /** 某文档的分片分页：内容、字数、向量状态、是否停用/人工修改 */
    @RequiresPermissions("kb:doc:list")
    @GetMapping("/documents/{id}/chunks")
    public TableDataInfo chunks(@PathVariable("id") Long id,
                                @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
                                @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
                                @RequestParam(value = "keyword", required = false) String keyword)
    {
        KnowledgeChunkService.ChunkPage page = chunkService.page(id, pageNum, pageSize, keyword);
        TableDataInfo table = new TableDataInfo();
        table.setRows(page.rows());
        table.setTotal(page.total());
        return table;
    }

    /** 在文档末尾手工追加一个分片 */
    @RequiresPermissions("kb:doc:edit")
    @Log(title = "AI知识库分片", businessType = BusinessType.INSERT)
    @PostMapping("/documents/{id}/chunks")
    public R addChunk(@PathVariable("id") Long id, @RequestBody ChunkContentRequest request)
    {
        return R.ok(chunkService.add(id, request.content()));
    }

    /** 修改分片内容（会重新生成这一块的向量） */
    @RequiresPermissions("kb:doc:edit")
    @Log(title = "AI知识库分片", businessType = BusinessType.UPDATE)
    @PutMapping("/chunks/{chunkId}")
    public R updateChunk(@PathVariable("chunkId") Long chunkId, @RequestBody ChunkContentRequest request)
    {
        return R.ok(chunkService.update(chunkId, request.content()));
    }

    @RequiresPermissions("kb:doc:edit")
    @Log(title = "AI知识库分片", businessType = BusinessType.UPDATE)
    @PutMapping("/chunks/{chunkId}/enabled/{enabled}")
    public R setChunkEnabled(@PathVariable("chunkId") Long chunkId, @PathVariable("enabled") int enabled)
    {
        chunkService.setEnabled(chunkId, enabled);
        return R.ok();
    }

    @RequiresPermissions("kb:doc:edit")
    @Log(title = "AI知识库分片", businessType = BusinessType.DELETE)
    @DeleteMapping("/chunks/{chunkId}")
    public R removeChunk(@PathVariable("chunkId") Long chunkId)
    {
        chunkService.delete(chunkId);
        return R.ok();
    }
}
