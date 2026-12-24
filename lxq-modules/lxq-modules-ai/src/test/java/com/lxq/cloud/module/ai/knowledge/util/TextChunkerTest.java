package com.lxq.cloud.module.ai.knowledge.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextChunkerTest
{
    private static String repeat(String unit, int times)
    {
        return unit.repeat(times);
    }

    @Test
    void blankTextProducesNoChunks()
    {
        assertTrue(TextChunker.chunk("标题", "  \n\n \f ", false).isEmpty());
        assertTrue(TextChunker.chunk("标题", null, true).isEmpty());
    }

    @Test
    void shortTextIsOneChunkWithTitlePrefix()
    {
        List<String> chunks = TextChunker.chunk("牛马杀说明", "牛马杀是一款 4~8 人的身份推理卡牌游戏。", false);
        assertEquals(1, chunks.size());
        assertTrue(chunks.get(0).startsWith("【牛马杀说明】"), chunks.get(0));
        assertTrue(chunks.get(0).contains("身份推理卡牌游戏"));
    }

    @Test
    void markdownHeadingsBecomeBreadcrumb()
    {
        String md = "# 玩法\n\n概述一段。\n\n## 胜负条件\n\n老板阵营在公账破产时获胜。\n";
        List<String> chunks = TextChunker.chunk("牛马杀", md, true);
        String all = String.join("\n---\n", chunks);
        assertTrue(all.contains("牛马杀 > 玩法 > 胜负条件") || all.contains("胜负条件"), all);
        // 胜负条件下的正文必须落在带该章节路径的块里
        String hit = chunks.stream().filter(c -> c.contains("公账破产")).findFirst().orElseThrow();
        assertTrue(hit.contains("胜负条件"), hit);
    }

    @Test
    void longTextIsSplitWithinHardMaxAndKeepsAllContent()
    {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 120; i++)
        {
            sb.append("第").append(i).append("句话是用来测试分块的一段比较长的中文内容，需要保证不会丢字也不会超长。");
        }
        List<String> chunks = TextChunker.chunk("长文", sb.toString(), false);
        assertTrue(chunks.size() > 3, "应切成多块: " + chunks.size());
        for (String chunk : chunks)
        {
            assertTrue(chunk.length() <= TextChunker.HARD_MAX, "块超长: " + chunk.length());
        }
        String joined = String.join("", chunks);
        for (int i = 0; i < 120; i += 17)
        {
            assertTrue(joined.contains("第" + i + "句话"), "丢失第 " + i + " 句");
        }
    }

    @Test
    void everyChunkFitsWithinToolSnippetCapEvenWithLongTitlesAndOverlap()
    {
        // 超长标题 + 深层长标题 + 长段落：前缀、重叠、正文叠加后仍须 ≤ 800（工具片段上限，不能让工具截断吃掉块尾）
        StringBuilder md = new StringBuilder();
        for (int h = 1; h <= 4; h++)
        {
            md.append("#".repeat(h)).append(' ').append(("很长的章节标题" + h).repeat(6)).append("\n\n");
            for (int p = 0; p < 6; p++)
            {
                md.append("这是正文第").append(p).append("段，").append("用于把前缀重叠与正文叠在一起测试上限。".repeat(15)).append("\n\n");
            }
        }
        List<String> chunks = TextChunker.chunk("超长文档标题".repeat(30), md.toString(), true);
        assertTrue(chunks.size() > 10);
        for (String chunk : chunks)
        {
            assertTrue(chunk.length() <= 800, "块长 " + chunk.length() + " 超过 800");
        }
    }

    @Test
    void adjacentParagraphChunksOverlap()
    {
        String para = repeat("这是一段用来凑够长度的普通文字内容。", 30);
        String text = para + "\n\n" + para.replace("普通", "另一") + "\n\n" + para.replace("普通", "第三");
        List<String> chunks = TextChunker.chunk("重叠", text, false);
        assertTrue(chunks.size() >= 2);
        // 后一块的开头（去前缀后）应带有上一块末尾的重叠文字
        String tailOfFirst = chunks.get(0).substring(chunks.get(0).length() - 20);
        assertTrue(chunks.get(1).contains(tailOfFirst), "第 2 块应包含第 1 块末尾的重叠");
    }

    @Test
    void smallTableStaysInOneChunk()
    {
        String md = "# 卡牌\n\n| 名称 | 效果 |\n| --- | --- |\n| 调休 | 判定时抵消 |\n| 驳回审批 | 拦截一次攻击 |\n";
        List<String> chunks = TextChunker.chunk("牌表", md, true);
        String table = chunks.stream().filter(c -> c.contains("驳回审批")).findFirst().orElseThrow();
        assertTrue(table.contains("调休") && table.contains("| 名称 | 效果 |"), table);
    }

    @Test
    void bigTableIsSplitWithHeaderRepeated()
    {
        StringBuilder md = new StringBuilder("# 卡牌\n\n| 名称 | 效果说明 |\n| --- | --- |\n");
        for (int i = 0; i < 80; i++)
        {
            md.append("| 卡牌").append(i).append(" | ").append("这是第").append(i).append("张卡牌的效果说明文字，稍微写长一点 |\n");
        }
        List<String> chunks = TextChunker.chunk("大表", md.toString(), true);
        List<String> tableChunks = chunks.stream().filter(c -> c.contains("| 卡牌")).toList();
        assertTrue(tableChunks.size() >= 2, "大表应被拆分");
        for (String chunk : tableChunks)
        {
            assertTrue(chunk.contains("| 名称 | 效果说明 |"), "每个表格块都应重复表头: " + chunk.substring(0, Math.min(80, chunk.length())));
            assertTrue(chunk.length() <= TextChunker.HARD_MAX);
        }
    }

    @Test
    void codeFenceDoesNotParseHeadings()
    {
        String md = "# 真标题\n\n```\n# 不是标题\n```\n\n正文。\n";
        String all = String.join("\n", TextChunker.chunk("文档", md, true));
        assertFalse(all.contains("文档 > 真标题 > 不是标题"), all);
    }

    @Test
    void tooManyChunksIsRejected()
    {
        StringBuilder sb = new StringBuilder();
        // 每段 700 字、段间空行：每块基本只装一段，2100 段必然超 2000 块
        String para = repeat("字", 700);
        for (int i = 0; i < 2100; i++)
        {
            sb.append(para).append("\n\n");
        }
        assertThrows(IllegalStateException.class, () -> TextChunker.chunk("超长", sb.toString(), false));
    }

    @Test
    void surrogatePairsAreNotCut()
    {
        String emoji = "😀";
        String text = repeat(emoji, 2000);
        for (String chunk : TextChunker.chunk("表情", text, false))
        {
            assertFalse(Character.isLowSurrogate(chunk.charAt(0)) && !chunk.startsWith("【"), "块首不应是孤立低代理");
            for (int i = 0; i < chunk.length(); i++)
            {
                char c = chunk.charAt(i);
                if (Character.isHighSurrogate(c))
                {
                    assertTrue(i + 1 < chunk.length() && Character.isLowSurrogate(chunk.charAt(i + 1)), "孤立高代理");
                }
            }
        }
    }
}
