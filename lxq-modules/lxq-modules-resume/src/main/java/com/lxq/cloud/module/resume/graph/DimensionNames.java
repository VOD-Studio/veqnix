package com.lxq.cloud.module.resume.graph;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 评分维度英文 key → 中文名映射（节点输出统一用中文展示）
 */
public final class DimensionNames {

    private DimensionNames() {
    }

    private static final Map<String, String> ZH = new LinkedHashMap<>();

    static {
        ZH.put("SKILL", "专业技能深度");
        ZH.put("COMMUNICATION", "沟通表达能力");
        ZH.put("STABILITY", "职业稳定性");
        ZH.put("EDUCATION", "学历背景含金量");
        ZH.put("PROJECT", "项目复杂度与影响力");
    }

    public static String zh(String key) {
        return ZH.getOrDefault(key, key);
    }

    /** {SKILL=0.3, ...} → 专业技能深度 30%、... */
    public static String zhWeights(Map<String, Double> weights) {
        return weights.entrySet().stream()
                .map(e -> zh(e.getKey()) + " " + (int) (e.getValue() * 100) + "%")
                .collect(Collectors.joining("、"));
    }

    /** {SKILL=7.5, ...} → 专业技能深度 7.5、... */
    public static String zhScores(Map<String, Double> scores) {
        return scores.entrySet().stream()
                .map(e -> zh(e.getKey()) + " " + e.getValue())
                .collect(Collectors.joining("、"));
    }
}
