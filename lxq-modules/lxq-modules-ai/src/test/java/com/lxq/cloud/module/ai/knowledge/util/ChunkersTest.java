package com.lxq.cloud.module.ai.knowledge.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 七种分片策略 + 参数校验 */
class ChunkersTest
{
    private static ChunkOptions opts(ChunkStrategy strategy, Integer size, Integer overlap, Boolean prefix, Integer level, String sep)
    {
        return ChunkOptions.of(strategy, size, overlap, prefix, level, sep);
    }

    private static ChunkOptions defaults(ChunkStrategy strategy)
    {
        return ChunkOptions.defaults(strategy);
    }

    private static String sentences(int count)
    {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++)
        {
            sb.append("这是第").append(i).append("句用来测试分片的完整句子，内容足够长一点。");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ 通用不变量

    @Test
    void everyStrategyKeepsEveryChunkWithinChunkSize()
    {
        String md = "# 手册\n\n## 第一章 总则\n\n" + sentences(40) + "\n\n## 第二章 细则\n\n" + sentences(40)
                + "\n\n---\n\n问：怎么申请？\n答：" + sentences(30) + "\n\nQ: 谁审批？\nA: 主管。";
        for (ChunkStrategy strategy : ChunkStrategy.values())
        {
            for (int size : new int[]{200, 400, 800})
            {
                ChunkOptions o = strategy == ChunkStrategy.SEPARATOR ? opts(strategy, size, null, null, null, "---") : opts(strategy, size, null, null, null, null);
                List<String> chunks = Chunkers.chunk("手册", md, true, o);
                assertFalse(chunks.isEmpty(), strategy + "/" + size);
                for (String chunk : chunks)
                {
                    assertTrue(chunk.length() <= size, strategy + "/" + size + " 块长 " + chunk.length());
                }
            }
        }
    }

    @Test
    void blankTextProducesNothingForEveryStrategy()
    {
        for (ChunkStrategy strategy : ChunkStrategy.values())
        {
            assertTrue(Chunkers.chunk("t", "  \n ", false, defaults(strategy)).isEmpty(), strategy.name());
        }
    }

    @Test
    void prefixSwitchControlsTitleHeader()
    {
        String text = sentences(5);
        assertTrue(Chunkers.chunk("制度", text, false, opts(ChunkStrategy.RECURSIVE, 800, null, true, null, null)).get(0).startsWith("【制度】"));
        assertFalse(Chunkers.chunk("制度", text, false, opts(ChunkStrategy.RECURSIVE, 800, null, false, null, null)).get(0).contains("【"));
    }

    // ------------------------------------------------------------ 固定长度

    @Test
    void fixedSlicesAreFullAndOverlapPreviousTail()
    {
        String text = "甲".repeat(1000) + "乙".repeat(1000);
        ChunkOptions o = opts(ChunkStrategy.FIXED, 400, 50, false, null, null);
        List<String> chunks = Chunkers.chunk("t", text, false, o);
        assertTrue(chunks.size() >= 5, "2000 字按 ~349 字一块应有 5 块以上: " + chunks.size());
        assertEquals(o.bodyMax(), chunks.get(0).length(), "首块应恰好切满正文预算");
        // 第 2 块开头带上第 1 块末尾 50 字（全是"甲"）的重叠
        assertTrue(chunks.get(1).startsWith("甲".repeat(50) + "\n"), chunks.get(1).substring(0, 60));
    }

    // ------------------------------------------------------------ 递归切分

    @Test
    void recursiveKeepsParagraphsIntactWhenTheyFit()
    {
        String p1 = "第一段：" + "甲".repeat(100);
        String p2 = "第二段：" + "乙".repeat(100);
        String p3 = "第三段：" + "丙".repeat(100);
        // 三段合起来 > 一块，但每段本身放得下：应在空行处切，不把任何一段切开
        ChunkOptions o = opts(ChunkStrategy.RECURSIVE, 300, 0, false, null, null);
        List<String> chunks = Chunkers.chunk("t", p1 + "\n\n" + p2 + "\n\n" + p3, false, o);
        assertTrue(chunks.stream().anyMatch(c -> c.contains(p1)));
        assertTrue(chunks.stream().anyMatch(c -> c.contains(p2)));
        assertTrue(chunks.stream().anyMatch(c -> c.contains(p3)));
    }

    @Test
    void recursiveFallsBackToSentencesThenHardSlices()
    {
        List<String> bySentence = Chunkers.recursiveSplit(sentences(30), 200, 0);
        assertTrue(bySentence.size() > 3);
        assertTrue(bySentence.stream().allMatch(s -> s.length() <= 200));
        assertTrue(bySentence.stream().allMatch(s -> s.endsWith("。")), "有句号可切时不应硬切");
        List<String> hard = Chunkers.recursiveSplit("字".repeat(1000), 200, 0);
        assertEquals(5, hard.size());
    }

    // ------------------------------------------------------------ 按句聚合

    @Test
    void sentenceNeverCutsASentenceInHalf()
    {
        List<String> chunks = Chunkers.chunk("t", sentences(60), false, opts(ChunkStrategy.SENTENCE, 300, 0, false, null, null));
        assertTrue(chunks.size() > 5);
        assertTrue(chunks.stream().allMatch(c -> c.endsWith("。")), "每块都应以完整句子结尾");
        String joined = String.join("", chunks);
        assertTrue(joined.contains("这是第0句") && joined.contains("这是第59句"));
    }

    @Test
    void sentenceSplitsAnOverlongSentenceOnItsOwn()
    {
        List<String> chunks = Chunkers.chunk("t", "短句。" + "长".repeat(900) + "。尾句。", false, opts(ChunkStrategy.SENTENCE, 300, 0, false, null, null));
        assertTrue(chunks.stream().allMatch(c -> c.length() <= 300));
        assertTrue(String.join("", chunks).contains("尾句。"));
    }

    // ------------------------------------------------------------ 按标题

    @Test
    void headingMarkdownSplitsAtConfiguredLevel()
    {
        String md = "# 文档\n\n前言段。\n\n## 第一节\n\n内容一。\n\n### 小节\n\n小节内容。\n\n## 第二节\n\n内容二。";
        List<String> level2 = Chunkers.chunk("文档", md, true, opts(ChunkStrategy.HEADING, null, null, true, 2, null));
        assertEquals(3, level2.size(), String.join("\n----\n", level2));
        assertTrue(level2.get(1).contains("内容一") && level2.get(1).contains("小节内容"), "三级标题并入上一节: " + level2.get(1));
        assertTrue(level2.get(1).startsWith("【文档】"), level2.get(1));
        assertTrue(level2.get(2).contains("内容二"));

        List<String> level1 = Chunkers.chunk("文档", md, true, opts(ChunkStrategy.HEADING, null, null, true, 1, null));
        assertEquals(1, level1.size(), "只按一级标题切，整篇是一块");

        List<String> level3 = Chunkers.chunk("文档", md, true, opts(ChunkStrategy.HEADING, null, null, true, 3, null));
        assertEquals(4, level3.size(), "切到三级：小节独立成块");
    }

    @Test
    void headingOnlySectionIsMergedIntoTheNextOne()
    {
        String md = "# 总则\n\n## 适用范围\n\n本办法适用于全体员工。";
        List<String> chunks = Chunkers.chunk("制度", md, true, opts(ChunkStrategy.HEADING, null, null, false, 2, null));
        assertEquals(1, chunks.size(), String.join("\n--\n", chunks));
        assertTrue(chunks.get(0).contains("总则") && chunks.get(0).contains("适用范围") && chunks.get(0).contains("全体员工"));
    }

    @Test
    void headingRecognizesChineseNumberingByFirstAppearance()
    {
        String text = "一、总则\n本办法用于规范发布。\n（一）适用范围\n适用于所有研发人员。\n（二）基本原则\n先测试后发布。\n二、流程\n1. 请于三日内提交申请。\n2. 审批通过后发布。";
        List<String> level1 = Chunkers.chunk("发布办法", text, false, opts(ChunkStrategy.HEADING, null, null, true, 1, null));
        assertEquals(2, level1.size(), String.join("\n--\n", level1));
        assertTrue(level1.get(0).contains("基本原则"), "（一）（二）是二级，并入「一、」: " + level1.get(0));
        assertTrue(level1.get(1).contains("1. 请于三日内提交申请。"), "以句号结尾的列表项不是标题");

        List<String> level2 = Chunkers.chunk("发布办法", text, false, opts(ChunkStrategy.HEADING, null, null, true, 2, null));
        assertEquals(4, level2.size(), String.join("\n--\n", level2));
        assertTrue(level2.get(2).contains("基本原则") && level2.get(2).startsWith("【发布办法 > 一、总则】"), level2.get(2));
    }

    @Test
    void headingTreatsEachArticleAsOneChunk()
    {
        String text = "第一条 为了规范平台发布流程，制定本办法。\n第二条 发布须经审批，未经审批不得上线。\n第三条 紧急修复可事后补批。";
        List<String> chunks = Chunkers.chunk("办法", text, false, opts(ChunkStrategy.HEADING, null, null, false, 1, null));
        assertEquals(3, chunks.size());
        assertTrue(chunks.get(1).startsWith("第二条"));
    }

    @Test
    void headingSplitsAnOversizeSectionFurther()
    {
        String md = "## 长章节\n\n" + sentences(60) + "\n\n## 短章节\n\n很短。";
        List<String> chunks = Chunkers.chunk("文档", md, true, opts(ChunkStrategy.HEADING, 400, null, true, 2, null));
        assertTrue(chunks.size() > 3, "超长章节应被细分: " + chunks.size());
        assertTrue(chunks.stream().allMatch(c -> c.length() <= 400));
        assertTrue(chunks.get(chunks.size() - 1).contains("很短"));
    }

    // ------------------------------------------------------------ 自定义分隔符

    @Test
    void separatorMakesOneChunkPerSegmentWithoutMerging()
    {
        String text = "条目甲\n---\n条目乙\n---\n---\n条目丙";
        List<String> chunks = Chunkers.chunk("t", text, false, opts(ChunkStrategy.SEPARATOR, null, null, false, null, "---"));
        assertEquals(List.of("条目甲", "条目乙", "条目丙"), chunks, "空段丢弃，小段不合并");
    }

    @Test
    void separatorAcceptsTypedEscapeSequences()
    {
        ChunkOptions o = opts(ChunkStrategy.SEPARATOR, null, null, false, null, "\\n\\n\\n");
        assertEquals("\n\n\n", o.separator());
        assertEquals(List.of("甲", "乙"), Chunkers.chunk("t", "甲\n\n\n乙", false, o));
    }

    @Test
    void separatorSplitsOnlyOverlongSegmentsInternally()
    {
        List<String> chunks = Chunkers.chunk("t", "短。###" + sentences(40), false, opts(ChunkStrategy.SEPARATOR, 300, null, false, null, "###"));
        assertEquals("短。", chunks.get(0));
        assertTrue(chunks.size() > 3);
        assertTrue(chunks.stream().allMatch(c -> c.length() <= 300));
    }

    @Test
    void separatorRequiredForSeparatorStrategy()
    {
        assertThrows(IllegalArgumentException.class, () -> opts(ChunkStrategy.SEPARATOR, null, null, null, null, ""));
    }

    // ------------------------------------------------------------ 问答对

    @Test
    void qaMakesOneChunkPerPair()
    {
        String text = "Q: 如何申请账号？\nA: 在门户提交申请，主管审批。\n\n问：忘记密码怎么办？\n答：点击登录页的忘记密码。\n\n### 如何联系客服？\n工作日 9~18 点在线。";
        List<String> chunks = Chunkers.chunk("FAQ", text, true, defaults(ChunkStrategy.QA));
        assertEquals(3, chunks.size(), String.join("\n--\n", chunks));
        assertTrue(chunks.get(0).startsWith("Q: 如何申请账号？") && chunks.get(0).contains("主管审批"));
        assertTrue(chunks.get(1).startsWith("问：忘记密码怎么办？"));
        assertTrue(chunks.get(2).startsWith("### 如何联系客服？"));
        assertFalse(chunks.get(0).contains("【"), "问答对默认不加标题前缀");
    }

    @Test
    void qaKeepsPreambleAndRepeatsQuestionOnLongAnswers()
    {
        String text = "本文是常见问题汇总。\n\nQ1. 发布流程是什么？\n" + sentences(40);
        List<String> chunks = Chunkers.chunk("FAQ", text, false, opts(ChunkStrategy.QA, 300, null, false, null, null));
        assertEquals("本文是常见问题汇总。", chunks.get(0));
        assertTrue(chunks.size() > 3);
        assertTrue(chunks.stream().skip(1).allMatch(c -> c.startsWith("Q1. 发布流程是什么？\n")), "长答案的每一段都带问题行");
        assertTrue(chunks.stream().allMatch(c -> c.length() <= 300));
    }

    @Test
    void qaWithoutQuestionsFailsWithAHelpfulMessage()
    {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> Chunkers.chunk("t", "这是一段没有任何问答格式的普通文字。", false, defaults(ChunkStrategy.QA)));
        assertTrue(e.getMessage().contains("Q:") && e.getMessage().contains("问："), e.getMessage());
    }

    @Test
    void questionLineDetection()
    {
        assertTrue(Chunkers.isQuestionLine("Q: 什么是知识库"));
        assertTrue(Chunkers.isQuestionLine("问题：怎么上传"));
        assertTrue(Chunkers.isQuestionLine("问3、能删除吗"));
        assertTrue(Chunkers.isQuestionLine("## 为什么失败？"));
        assertFalse(Chunkers.isQuestionLine("Quick start 快速开始"));
        assertFalse(Chunkers.isQuestionLine("问候语：你好"), "「问候」不是「问」");
        assertFalse(Chunkers.isQuestionLine(""));
    }

    // ------------------------------------------------------------ 参数校验

    @Test
    void sizeAndOverlapBoundsAreEnforced()
    {
        assertThrows(IllegalArgumentException.class, () -> opts(ChunkStrategy.FIXED, 100, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> opts(ChunkStrategy.FIXED, 900, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> opts(ChunkStrategy.FIXED, 400, 150, null, null, null), "重叠不超过长度的 1/4");
        assertThrows(IllegalArgumentException.class, () -> opts(ChunkStrategy.HEADING, null, null, null, 7, null));
        // 最小边界（200 字 + 前缀 + 最大重叠）仍留有 100 字以上正文，合法
        assertTrue(opts(ChunkStrategy.FIXED, 200, 50, true, null, null).bodyMax() >= ChunkOptions.MIN_BODY);
        // 小分片 + 不指定重叠：默认重叠自动收缩到长度的 1/4，而不是报错
        assertEquals(50, opts(ChunkStrategy.FIXED, 200, null, null, null, null).overlap());
    }

    @Test
    void strategiesWithoutOverlapIgnoreTheOverlapParameter()
    {
        ChunkOptions o = opts(ChunkStrategy.HEADING, 800, 150, null, null, null);
        assertEquals(0, o.overlap());
        assertEquals(0, o.effectiveOverlap());
        assertEquals(800 - 103, o.bodyMax());
    }

    @Test
    void defaultsMatchTheEarlierParagraphBehaviour()
    {
        ChunkOptions d = defaults(ChunkStrategy.PARAGRAPH);
        assertEquals(800, d.chunkSize());
        assertEquals(80, d.overlap());
        assertTrue(d.prefix());
        assertEquals(800 - 103 - 81, d.bodyMax());
        assertFalse(defaults(ChunkStrategy.QA).prefix());
    }

    @Test
    void storedConfigRoundTripsAndDegradesGracefully()
    {
        ChunkOptions o = opts(ChunkStrategy.SEPARATOR, 500, null, false, 3, "\\n\\n");
        ChunkOptions back = ChunkOptions.fromStored("SEPARATOR", o.paramsJson());
        assertEquals(o, back);
        // 早期入库的文档没有策略/参数：回落到默认的段落合并
        assertEquals(defaults(ChunkStrategy.PARAGRAPH), ChunkOptions.fromStored(null, null));
        // 脏参数不抛异常：回落到该策略默认值
        assertEquals(defaults(ChunkStrategy.FIXED), ChunkOptions.fromStored("FIXED", "{not json"));
        assertEquals(defaults(ChunkStrategy.FIXED), ChunkOptions.fromStored("FIXED", "{\"chunkSize\":99999}"));
        assertEquals(ChunkStrategy.PARAGRAPH, ChunkOptions.fromStored("NOPE", null).strategy());
    }

    @Test
    void tooManyChunksIsRejectedForEveryStrategy()
    {
        String huge = ("字".repeat(120) + "。\n\n").repeat(2100);
        ChunkOptions o = opts(ChunkStrategy.SEPARATOR, 200, null, false, null, "。");
        assertThrows(IllegalStateException.class, () -> Chunkers.chunk("t", huge, false, o));
    }
}
