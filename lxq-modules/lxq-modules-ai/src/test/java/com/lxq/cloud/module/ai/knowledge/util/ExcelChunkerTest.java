package com.lxq.cloud.module.ai.knowledge.util;

import com.lxq.cloud.module.ai.service.AiAttachmentService.ExtractedTable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** EXCEL 策略的行分块规则：表头每块重复、行不拆半、预算/行数聚合、跨工作表 */
class ExcelChunkerTest
{
    private static ExtractedTable table(String name, int dataRows, String... headers)
    {
        List<List<String>> rows = new ArrayList<>();
        rows.add(new ArrayList<>(List.of(headers)));
        for (int i = 1; i <= dataRows; i++)
        {
            rows.add(new ArrayList<>(List.of("第" + i + "行", "内容" + i, "备注" + i)));
        }
        return new ExtractedTable(name, rows);
    }

    @Test
    void everyBlockCarriesSheetPrefixAndRepeatedHeader()
    {
        ChunkOptions options = ChunkOptions.of(ChunkStrategy.EXCEL, 800, null, null, null, null);
        List<String> blocks = ExcelChunker.chunk("人员名册", List.of(table("Sheet1", 25, "姓名", "字段", "备注")), options);
        assertEquals(2, blocks.size(), "25 行 × 行数上限 20 应切成 2 块");
        for (String block : blocks)
        {
            assertTrue(block.startsWith("【人员名册 · Sheet1】\n"), block);
            assertTrue(block.contains("| 姓名 |"), "表头必须每块重复: " + block.substring(0, 120));
            assertTrue(block.contains("| --- | --- | --- |"), "Markdown 分隔行按 3 列生成");
        }
        // 第一块 20 行、第二块 5 行（前缀 + 表头 + 分隔行共 3 行额外）
        assertEquals(20, blocks.get(0).split("\n").length - 3);
        assertEquals(5, blocks.get(1).split("\n").length - 3);
    }

    @Test
    void sheetNameAlwaysInPrefixEvenWhenPrefixStoredFalse()
    {
        // 脏配置：存了 prefix=false（EXCEL 强制前缀在 of() 归一，这里直接构造再验证 chunk 不看开关）
        ChunkOptions options = new ChunkOptions(ChunkStrategy.EXCEL, 800, 0, false, 2, null);
        List<String> blocks = ExcelChunker.chunk("手册", List.of(table("花名册", 2, "A", "B", "C")), options);
        assertEquals(1, blocks.size());
        assertTrue(blocks.get(0).startsWith("【手册 · 花名册】"));
    }

    @Test
    void charBudgetSplitsBeforeRowLimit()
    {
        // 分片长度 200：每行约 20 字，10 行左右就该切，远早于 20 行上限
        ChunkOptions options = ChunkOptions.of(ChunkStrategy.EXCEL, 200, null, null, null, null);
        List<String> blocks = ExcelChunker.chunk("表", List.of(table("S", 50)), options);
        assertTrue(blocks.size() > 2, "预算切分应先于行数上限: " + blocks.size());
        for (String block : blocks)
        {
            assertTrue(block.length() < 200 + 60, "块长度应贴近预算（单行不截断允许略超）: " + block.length());
        }
    }

    @Test
    void longRowIsNeverSplit()
    {
        List<List<String>> rows = new ArrayList<>();
        rows.add(new ArrayList<>(List.of("问题", "答案")));
        rows.add(new ArrayList<>(List.of("超长问题", "长".repeat(500))));
        List<String> blocks = ExcelChunker.chunk("FAQ表", List.of(new ExtractedTable("FAQ", rows)),
                ChunkOptions.of(ChunkStrategy.EXCEL, 200, null, null, null, null));
        assertEquals(1, blocks.size(), "单行超预算也不得拆行");
        assertTrue(blocks.get(0).contains("长".repeat(500)));
    }

    @Test
    void multipleSheetsNeverShareBlocks()
    {
        ChunkOptions options = ChunkOptions.of(ChunkStrategy.EXCEL, 800, null, null, null, null);
        List<String> blocks = ExcelChunker.chunk("工作簿", List.of(table("SheetA", 3), table("SheetB", 3)), options);
        assertEquals(2, blocks.size());
        assertTrue(blocks.get(0).contains("SheetA"));
        assertTrue(blocks.get(1).contains("SheetB"));
        assertFalse(blocks.get(0).contains("SheetB"));
    }

    @Test
    void exceedingChunkLimitThrowsReadableError()
    {
        ChunkOptions options = ChunkOptions.of(ChunkStrategy.EXCEL, 800, null, null, null, null);
        List<ExtractedTable> tables = new ArrayList<>();
        for (int t = 0; t < 120; t++)
        {
            tables.add(table("Sheet" + t, 400));
        }
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> ExcelChunker.chunk("大簿", tables, options));
        assertTrue(e.getMessage().contains("分片数超过"), e.getMessage());
    }

    @Test
    void excelStrategyForcesPrefixInOptions()
    {
        ChunkOptions forced = ChunkOptions.of(ChunkStrategy.EXCEL, 800, null, false, null, null);
        assertTrue(forced.prefix(), "EXCEL 策略应强制开启前缀");
        assertTrue(ChunkStrategy.EXCEL.forcesPrefix());
        assertFalse(ChunkStrategy.EXCEL.usesPrefixToggle());
        assertTrue(ChunkStrategy.PARAGRAPH.usesPrefixToggle());
        // 存量脏参数还原后同样被归一为强制前缀
        assertTrue(ChunkOptions.fromStored("EXCEL", "{\"prefix\":false}").prefix());
    }

    @Test
    void excelStrategyHasNoOverlap()
    {
        ChunkOptions options = ChunkOptions.of(ChunkStrategy.EXCEL, 800, 200, null, null, null);
        assertEquals(0, options.effectiveOverlap(), "行记录独立，EXCEL 不加重叠");
    }
}
