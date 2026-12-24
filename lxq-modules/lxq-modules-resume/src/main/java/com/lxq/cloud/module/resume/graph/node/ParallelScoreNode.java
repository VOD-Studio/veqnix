package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.graph.DimensionNames;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.service.ScoringService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点5：五维并行评分（5 路 Agent 并发，CompletableFuture）。
 * 维度：专业技能深度 / 沟通表达 / 职业稳定性 / 学历背景 / 项目复杂度。
 */
@Component
@RequiredArgsConstructor
public class ParallelScoreNode implements NodeAction {

    private final CandidateRepository candidateRepository;
    private final ScoringService scoringService;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        Long candidateId = state.value(FlowKeys.CANDIDATE_ID, 0L).longValue();
        String flowId = state.value(FlowKeys.FLOW_ID, "");
        Candidate c = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new IllegalStateException("候选人不存在: " + candidateId));

        Map<String, Double> scores = scoringService.scoreAll(c, flowId);

        Map<String, Object> map = new HashMap<>();
        map.put(FlowKeys.SCORES, scores);
        map.put(FlowKeys.NODE_DETAIL, "五维评分（0-10）：" + DimensionNames.zhScores(scores));
        map.put(FlowKeys.LOGS, List.of("[并行评分] " + DimensionNames.zhScores(scores)));
        return map;
    }
}
