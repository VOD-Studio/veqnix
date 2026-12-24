package com.lxq.cloud.module.ai.knowledge.util;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion（纯函数）：把关键词路与向量路各自的名次合成一个总排名。
 *
 * <p>score(d) = Σ 1 / (k + rank_i(d))，rank 从 1 起，k 取 60（原论文推荐值）。只用名次不用原始分数，
 * 因此 FULLTEXT 相关度与余弦相似度量纲不同也无需归一化；两路都排在前面的块会自然被抬到最前。</p>
 *
 * @author lxq
 */
public final class RrfFusion
{
    public static final int K = 60;

    private RrfFusion()
    {
    }

    public record Fused(long id, double score, Integer keywordRank, Integer vectorRank)
    {
        int bestRank()
        {
            int a = keywordRank == null ? Integer.MAX_VALUE : keywordRank;
            int b = vectorRank == null ? Integer.MAX_VALUE : vectorRank;
            return Math.min(a, b);
        }
    }

    /**
     * @param keywordIds 关键词路结果（已按相关度从高到低）
     * @param vectorIds  向量路结果（已按相似度从高到低）
     * @param topN       融合后保留条数
     */
    public static List<Fused> fuse(List<Long> keywordIds, List<Long> vectorIds, int topN)
    {
        Map<Long, int[]> ranks = new HashMap<>();
        rank(ranks, keywordIds, 0);
        rank(ranks, vectorIds, 1);
        List<Fused> fused = new ArrayList<>(ranks.size());
        for (Map.Entry<Long, int[]> entry : ranks.entrySet())
        {
            int keyword = entry.getValue()[0];
            int vector = entry.getValue()[1];
            double score = (keyword > 0 ? 1.0 / (K + keyword) : 0) + (vector > 0 ? 1.0 / (K + vector) : 0);
            fused.add(new Fused(entry.getKey(), score, keyword > 0 ? keyword : null, vector > 0 ? vector : null));
        }
        // 分数相同（两路名次互换等）时，谁在任一路排名更靠前谁在前，最后按 id 稳定排序
        fused.sort(Comparator.comparingDouble(Fused::score).reversed()
                .thenComparingInt(Fused::bestRank)
                .thenComparingLong(Fused::id));
        return fused.size() > topN ? new ArrayList<>(fused.subList(0, Math.max(0, topN))) : fused;
    }

    private static void rank(Map<Long, int[]> ranks, List<Long> ids, int slot)
    {
        if (ids == null)
        {
            return;
        }
        int position = 0;
        for (Long id : ids)
        {
            if (id == null)
            {
                continue;
            }
            position++;
            // 同一 id 在一路里重复出现只取第一次（最靠前）名次
            int[] pair = ranks.computeIfAbsent(id, key -> new int[2]);
            if (pair[slot] == 0)
            {
                pair[slot] = position;
            }
        }
    }
}
