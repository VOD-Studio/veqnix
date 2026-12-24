package com.lxq.cloud.module.ai.knowledge.service;

import com.lxq.cloud.module.ai.knowledge.util.ChunkOptions;
import com.lxq.cloud.module.ai.knowledge.util.ChunkStrategy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 图片分片正文的组装规则（前缀开关 / 展示上限截断） */
class KnowledgeIndexerTest
{
    @Test
    void imageChunkContentCarriesTitlePrefixWhenEnabled()
    {
        ChunkOptions options = ChunkOptions.defaults(ChunkStrategy.PARAGRAPH);
        String content = KnowledgeIndexer.imageChunkContent("牛马杀玩法手册", options, 2, "这张图展示了年终奖的结算流程……");
        assertTrue(content.startsWith("【牛马杀玩法手册 · 附图2】\n"), content);
        assertTrue(content.contains("年终奖的结算流程"));
    }

    @Test
    void imageChunkContentOmitsPrefixWhenDisabled()
    {
        ChunkOptions options = ChunkOptions.of(ChunkStrategy.FIXED, 200, null, false, null, null);
        assertEquals("纯描述", KnowledgeIndexer.imageChunkContent("手册", options, 1, "纯描述"));
    }

    @Test
    void imageChunkContentIsCappedAtDisplayLimit()
    {
        ChunkOptions options = ChunkOptions.defaults(ChunkStrategy.PARAGRAPH);
        String content = KnowledgeIndexer.imageChunkContent("手册", options, 1, "字".repeat(1000));
        assertEquals(ChunkOptions.MAX_SIZE, content.length(), "整块（含省略号）不得超过展示上限");
        assertTrue(content.endsWith("…"));
    }
}
