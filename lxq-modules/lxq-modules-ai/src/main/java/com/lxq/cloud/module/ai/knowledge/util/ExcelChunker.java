package com.lxq.cloud.module.ai.knowledge.util;

import com.lxq.cloud.module.ai.service.AiAttachmentService.ExtractedTable;

import java.util.ArrayList;
import java.util.List;

/**
 * EXCEL 策略的行分块：一个工作表切成若干块，每块 =【文档标题 · 工作表名】+ 表头（Markdown 表格行 + 分隔行）+
 * 连续若干行数据。表头每块重复（块脱离上下文仍是完整表格），<b>一行数据永不拆成两半</b>——
 * 行是 Excel 的最小检索单元，拆半行两头都不是完整记录。
 *
 * <p>块大小按"分片长度"（整块含前缀）预算聚合，单块数据行数上限 {@value #MAX_ROWS_PER_BLOCK}——
 * 短行表（一行十来字）不设行数上限会把几十行塞进一块，检索粒度失控。
 * 与图片描述分片同理，单行/表头超预算时<b>不截断</b>（数据完整性优先，展示层有 800 字软顶）。</p>
 *
 * @author lxq
 */
public final class ExcelChunker
{
    /** 单块数据行数上限（防短行把块塞成大杂烩） */
    public static final int MAX_ROWS_PER_BLOCK = 20;

    private ExcelChunker()
    {
    }

    /**
     * @param title   文档标题（进块前缀）
     * @param tables  工作表结构（每个表：名称 + 全部非空行，首行为表头）
     * @param options 分片参数（只用到 chunkSize 与 pathMax；前缀恒开——工作表名必须进前缀）
     * @throws IllegalStateException 分片数超过上限
     */
    public static List<String> chunk(String title, List<ExtractedTable> tables, ChunkOptions options)
    {
        List<String> result = new ArrayList<>();
        for (ExtractedTable table : tables)
        {
            chunkSheet(title, table, options, result);
        }
        return result;
    }

    private static void chunkSheet(String title, ExtractedTable table, ChunkOptions options, List<String> result)
    {
        List<List<String>> rows = table.rows();
        int columns = rows.stream().mapToInt(List::size).max().orElse(0);
        // 前缀预算自带（不吃 options.pathMax 的 prefix 开关门控）：工作表名必须进前缀，这是本策略的硬语义
        int pathBudget = Math.min(100, options.chunkSize() / 5);
        String prefix = "【" + ChunkKit.trimPath(title + " · " + table.sheetName(), pathBudget) + "】\n";
        String header = rowOf(rows.get(0), columns) + "\n" + separatorOf(columns);
        StringBuilder block = null;
        int blockRows = 0;
        for (int i = 1; i < rows.size(); i++)
        {
            String line = rowOf(rows.get(i), columns);
            if (block == null)
            {
                block = new StringBuilder(prefix).append(header);
                blockRows = 0;
            }
            // 已有数据行且（预算满 或 行数满）→ 收块另起；首行必收（再宽的表也保证每块至少一行，不会死循环）
            if (blockRows > 0 && (block.length() + line.length() + 1 > options.chunkSize()
                    || blockRows >= MAX_ROWS_PER_BLOCK))
            {
                result.add(block.toString());
                if (result.size() > ChunkKit.MAX_CHUNKS)
                {
                    throw new IllegalStateException("文档过长：分片数超过 " + ChunkKit.MAX_CHUNKS
                            + " 块上限，请调大分片长度或精简表格");
                }
                block = new StringBuilder(prefix).append(header);
                blockRows = 0;
            }
            block.append('\n').append(line);
            blockRows++;
        }
        if (block != null)
        {
            result.add(block.toString());
        }
    }

    private static String separatorOf(int columns)
    {
        StringBuilder separator = new StringBuilder("|");
        for (int c = 0; c < columns; c++)
        {
            separator.append(" --- |");
        }
        return separator.toString();
    }

    // 与 AiAttachmentService.markdownTable 同款行格式/转义规则（两处刻意保持一致）
    private static String rowOf(List<String> cells, int columns)
    {
        StringBuilder sb = new StringBuilder("|");
        for (int c = 0; c < columns; c++)
        {
            String value = c < cells.size() ? cells.get(c) : "";
            sb.append(' ').append(value.replace("|", "\\|").replace("\r", " ").replace("\n", " ")).append(" |");
        }
        return sb.toString();
    }
}
