package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.cloud.module.ai.knowledge.util.ChunkOptions;
import com.lxq.cloud.module.ai.knowledge.util.ChunkStrategy;
import com.lxq.cloud.module.ai.knowledge.util.Chunkers;
import com.lxq.cloud.module.ai.knowledge.util.ExcelChunker;
import com.lxq.cloud.module.ai.service.AiAttachmentService;
import com.lxq.cloud.module.ai.service.AiAttachmentService.ExtractedTable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * 分片调度：Excel 文件与 EXCEL 策略在这里汇合——预览与正式索引共用同一套判定，保证所见即所得。
 *
 * <ul>
 * <li>Excel 文件 + EXCEL 策略 → {@link ExcelChunker} 行分块（结构化通道，不经过纯文本）；</li>
 * <li>Excel 文件 + 其他策略 → 在表格 Markdown（extractFullText 对 xlsx/xls 的输出）上跑通用策略；</li>
 * <li>非 Excel 文件选 EXCEL → 按段落合并语义回落（登记/预览入口已明确报错，这里只兜历史脏配置）。</li>
 * </ul>
 *
 * @author lxq
 */
@Service
public class SpreadsheetChunkService
{
    private final AiAttachmentService attachmentService;

    public SpreadsheetChunkService(AiAttachmentService attachmentService)
    {
        this.attachmentService = attachmentService;
    }

    /** 是否 Excel 文件（按扩展名） */
    public static boolean isSpreadsheet(String fileName)
    {
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        return name.endsWith(".xlsx") || name.endsWith(".xls");
    }

    /**
     * 按文件类型与策略分派分片。{@code text} 为 {@link AiAttachmentService#extractFullText} 的输出
     * （xlsx/xls 时已是表格 Markdown），仅通用策略路径使用。
     */
    public List<String> chunk(String url, String fileName, String title, String text, boolean markdown, ChunkOptions options)
    {
        if (isSpreadsheet(fileName))
        {
            List<ExtractedTable> tables = attachmentService.extractTables(url, fileName);
            if (!tables.isEmpty())
            {
                if (options.strategy() == ChunkStrategy.EXCEL)
                {
                    return ExcelChunker.chunk(title, tables, options);
                }
                // Excel + 通用策略：表格 Markdown 按 Markdown 文档切（## 工作表名 可被标题识别吃到）
                return Chunkers.chunk(title, text, true, options);
            }
        }
        else if (options.strategy() == ChunkStrategy.EXCEL)
        {
            options = ChunkOptions.defaults(ChunkStrategy.PARAGRAPH);
        }
        return Chunkers.chunk(title, text, markdown, options);
    }
}
