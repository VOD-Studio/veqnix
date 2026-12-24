package com.lxq.cloud.module.ai.knowledge.util;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** RRF 融合、向量编解码、问句关键词处理三个纯函数工具的单测 */
class RetrievalUtilTest
{
    // ------------------------------------------------------------ RRF

    @Test
    void rrfRewardsChunksPresentInBothRoutes()
    {
        // 1 在两路都靠前；2 只在关键词路第 1；3 只在向量路第 1
        List<RrfFusion.Fused> fused = RrfFusion.fuse(List.of(2L, 1L), List.of(3L, 1L), 6);
        assertEquals(1L, fused.get(0).id());
        assertEquals(3, fused.size());
        assertEquals(2, fused.get(0).keywordRank());
        assertEquals(2, fused.get(0).vectorRank());
    }

    @Test
    void rrfScoreMatchesFormula()
    {
        List<RrfFusion.Fused> fused = RrfFusion.fuse(List.of(10L), List.of(10L), 6);
        assertEquals(2.0 / (RrfFusion.K + 1), fused.get(0).score(), 1e-12);
    }

    @Test
    void rrfSingleRouteStillWorksAndRespectsTopN()
    {
        List<RrfFusion.Fused> fused = RrfFusion.fuse(List.of(5L, 6L, 7L, 8L), List.of(), 2);
        assertEquals(List.of(5L, 6L), fused.stream().map(RrfFusion.Fused::id).toList());
        assertNull(fused.get(0).vectorRank());
        assertTrue(RrfFusion.fuse(List.of(), null, 6).isEmpty());
    }

    @Test
    void rrfTieBreaksDeterministically()
    {
        // 1 与 2 总分相同（互换名次）：按 id 稳定排序
        List<RrfFusion.Fused> fused = RrfFusion.fuse(List.of(2L, 1L), List.of(1L, 2L), 6);
        assertEquals(List.of(1L, 2L), fused.stream().map(RrfFusion.Fused::id).toList());
    }

    @Test
    void rrfDuplicateIdWithinRouteCountsOnce()
    {
        List<RrfFusion.Fused> fused = RrfFusion.fuse(List.of(1L, 1L, 2L), List.of(), 6);
        assertEquals(1, fused.get(0).keywordRank());
        // 重复项仍占一个名次位置：id=2 排在第 3 位
        assertEquals(3, fused.get(1).keywordRank());
        assertEquals(2, fused.size());
    }

    // ------------------------------------------------------------ 向量编码

    @Test
    void vectorCodecRoundTrip()
    {
        float[] vector = {0.5f, -0.25f, 1.0f, 0f};
        byte[] bytes = VectorCodec.encode(vector);
        assertEquals(16, bytes.length);
        assertArrayEquals(vector, VectorCodec.decode(bytes, 4));
    }

    @Test
    void vectorCodecIsLittleEndian()
    {
        byte[] bytes = VectorCodec.encode(new float[]{1.0f});
        // 1.0f = 0x3F800000，小端字节序 00 00 80 3F
        assertArrayEquals(new byte[]{0x00, 0x00, (byte) 0x80, 0x3F}, bytes);
    }

    @Test
    void vectorCodecRejectsWrongDimension()
    {
        byte[] bytes = VectorCodec.encode(new float[]{1f, 2f});
        assertThrows(IllegalArgumentException.class, () -> VectorCodec.decode(bytes, 3));
        assertThrows(IllegalArgumentException.class, () -> VectorCodec.decode(null, 2));
    }

    @Test
    void normalizeMakesUnitLengthAndDotIsCosine()
    {
        float[] a = VectorCodec.normalize(new float[]{3f, 4f});
        assertEquals(1.0, VectorCodec.dot(a, a), 1e-6);
        float[] b = VectorCodec.normalize(new float[]{4f, 3f});
        assertEquals(24.0 / 25.0, VectorCodec.dot(a, b), 1e-6);
        float[] zero = VectorCodec.normalize(new float[]{0f, 0f});
        assertEquals(0f, zero[0]);
        assertTrue(Float.isNaN(VectorCodec.dot(new float[1], new float[2])));
    }

    // ------------------------------------------------------------ 问句处理

    @Test
    void questionWordsAreStrippedBeforeBigrams()
    {
        assertEquals(List.of("牛马杀", "玩"), QueryTerms.segments("牛马杀怎么玩？"));
        assertEquals(Set.of("牛马", "马杀"), QueryTerms.bigrams("牛马杀怎么玩？"));
        assertEquals("牛马杀 玩", QueryTerms.keywordQuery("牛马杀怎么玩？"));
    }

    @Test
    void asciiWordsAreKeptWhole()
    {
        Set<String> grams = QueryTerms.bigrams("Redis 缓存怎么清理");
        assertTrue(grams.contains("redis"));
        assertTrue(grams.contains("缓存"));
        assertTrue(grams.contains("清理"));
        assertFalse(grams.contains("re"));
    }

    @Test
    void greetingYieldsNoUsefulBigrams()
    {
        assertTrue(QueryTerms.bigrams("你好").size() <= 1);
        assertTrue(QueryTerms.bigrams("吗？").isEmpty());
        // 全是疑问词时关键词查询退回原句，不能给 FULLTEXT 一个空串
        assertEquals("怎么办", QueryTerms.keywordQuery("怎么办"));
        assertEquals("", QueryTerms.keywordQuery(null));
    }

    @Test
    void chunkBigramsCoverQuestionBigrams()
    {
        Set<String> chunk = QueryTerms.chunkBigrams("【牛马杀说明】\n老板阵营在公账破产时获胜。");
        Set<String> question = QueryTerms.bigrams("牛马杀的胜负条件是什么");
        long hit = question.stream().filter(chunk::contains).count();
        assertTrue(hit >= 2, "牛马/马杀 应命中: " + question + " vs hit=" + hit);
    }
}
