package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.entity.FlowInstance;
import com.lxq.cloud.module.resume.entity.RuleConfig;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.FlowInstanceRepository;
import com.lxq.cloud.module.resume.repository.QuestionRepository;
import com.lxq.cloud.module.resume.repository.RuleConfigRepository;
import com.lxq.cloud.module.resume.service.RuleEngineService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 节点10：面试等级判定与通过决策。
 * 最终总分 = 初筛综合评分 * weight.screen + 笔试分 * (1 - weight.screen)，映射 S/A/B/C/D。
 */
@Component
@RequiredArgsConstructor
public class DecisionNode implements NodeAction {

    private final RuleEngineService ruleEngineService;
    private final RuleConfigRepository ruleConfigRepository;
    private final FlowInstanceRepository flowInstanceRepository;
    private final QuestionRepository questionRepository;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        String flowId = state.value(FlowKeys.FLOW_ID, "");
        double totalScore = state.value(FlowKeys.TOTAL_SCORE, 0.0);
        // 笔试分以 DB 中（HR 确认/调整后的）各题分数为准重新计算
        double examScore = questionRepository.findByFlowIdOrderByIdAsc(flowId).stream()
                .mapToDouble(q -> q.getScore() == null ? 0 : q.getScore())
                .average().orElse(0);
        examScore = Math.round(examScore * 10) / 10.0;

        Map<String, String> rules = ruleConfigRepository.findAll().stream()
                .filter(r -> Boolean.TRUE.equals(r.getEnabled()))
                .collect(Collectors.toMap(RuleConfig::getRuleKey, RuleConfig::getRuleValue, (a, b) -> a));
        double screenWeight = Double.parseDouble(rules.getOrDefault("decision.weight.screen", "0.5").trim());

        double finalScore = Math.round((totalScore * screenWeight + examScore * (1 - screenWeight)) * 10) / 10.0;
        String grade = ruleEngineService.mapGrade(finalScore, rules);
        boolean passed = ruleEngineService.isPassGrade(grade, rules);

        flowInstanceRepository.findByFlowId(flowId).ifPresent(f -> {
            f.setFinalScore(finalScore);
            f.setFinalGrade(grade);
            flowInstanceRepository.save(f);
        });

        Map<String, Object> map = new HashMap<>();
        map.put(FlowKeys.FINAL_SCORE, finalScore);
        map.put(FlowKeys.GRADE, grade);
        map.put(FlowKeys.DECISION_PASSED, passed);
        map.put(FlowKeys.NODE_DETAIL, String.format(
                "初筛 %.1f × %.1f + 笔试 %.1f × %.1f = 总分 %.1f → 等级 %s → %s",
                totalScore, screenWeight, examScore, 1 - screenWeight, finalScore, grade,
                passed ? "通过" : "不通过（低于 " + rules.getOrDefault("decision.pass.grade", "B") + " 级）"));
        map.put(FlowKeys.LOGS, List.of("[等级判定] 总分=" + finalScore + " 等级=" + grade + " " + (passed ? "通过" : "不通过")));
        if (!passed) {
            map.put(FlowKeys.REJECT_REASON, "面试总分 " + finalScore + "（等级 " + grade + "）未达到通过线");
            map.put(FlowKeys.NODE_PASSED, false);
        }
        return map;
    }
}
