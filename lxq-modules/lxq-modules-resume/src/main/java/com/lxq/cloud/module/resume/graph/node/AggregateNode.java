package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.graph.DimensionNames;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.service.RuleEngineService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点6：评分汇总。按可配置权重加权求和（0-100），生成初筛综合评分。
 */
@Component
@RequiredArgsConstructor
public class AggregateNode implements NodeAction {

    private final RuleEngineService ruleEngineService;

    /**
     * 纯函数：加权汇总（供单元测试）
     *
     * @param scores  维度 -> 0-10 分
     * @param weights 维度 -> 权重
     * @return 0-100 综合评分
     */
    public static double aggregate(Map<String, Double> scores, Map<String, Double> weights) {
        double sum = 0;
        double weightSum = 0;
        for (Map.Entry<String, Double> entry : scores.entrySet()) {
            double w = weights.getOrDefault(entry.getKey(), 0.2);
            sum += entry.getValue() * w;
            weightSum += w;
        }
        if (weightSum <= 0) {
            return 0;
        }
        // 0-10 加权均值放大到 0-100
        return Math.round(sum / weightSum * 100) / 10.0;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> apply(OverAllState state) {
        Map<String, Double> scores = (Map<String, Double>) state.value(FlowKeys.SCORES)
                .orElse(new LinkedHashMap<>());
        Map<String, Double> weights = ruleEngineService.loadScoreWeights();

        double totalScore = aggregate(scores, weights);

        Map<String, Object> map = new HashMap<>();
        map.put(FlowKeys.TOTAL_SCORE, totalScore);
        map.put(FlowKeys.NODE_DETAIL, String.format("综合评分 %.1f/100（权重：%s）",
                totalScore, DimensionNames.zhWeights(weights)));
        map.put(FlowKeys.LOGS, List.of("[评分汇总] 综合评分=" + totalScore));
        return map;
    }
}
