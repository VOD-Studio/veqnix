package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.JobPosition;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.repository.JobPositionRepository;
import com.lxq.cloud.module.resume.service.RuleEngineService;
import com.lxq.cloud.module.resume.service.RuleResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点2：硬性条件初筛（规则过滤器）。
 * 不通过时 FILTER_PASSED=false 走 reject 分支，节点标记为“不通过”（红色）。
 */
@Component
@RequiredArgsConstructor
public class FilterNode implements NodeAction {

    private final CandidateRepository candidateRepository;
    private final JobPositionRepository jobPositionRepository;
    private final RuleEngineService ruleEngineService;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        Long candidateId = state.value(FlowKeys.CANDIDATE_ID, 0L).longValue();
        Candidate candidate = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new IllegalStateException("候选人不存在: " + candidateId));

        if ("FAILED".equals(candidate.getExtractStatus()) || ExtractNode.incomplete(candidate)) {
            throw new IllegalStateException("简历资料尚未核实，不能继续筛选");
        }
        // 岗位表配置（必需技能/最低年限/类别）优先于全局规则
        JobPosition position = jobPositionRepository.findByName(nullSafe(candidate.getTargetPosition()))
                .filter(p -> Boolean.TRUE.equals(p.getEnabled()))
                .orElse(null);
        RuleResult result = ruleEngineService.evaluate(candidate, position);

        Map<String, Object> map = new HashMap<>();
        map.put(FlowKeys.FILTER_PASSED, result.isPassed());
        if (result.isPassed()) {
            // 通过时展示各硬性条件的判定明细（含年限判断）
            Integer minYears = position != null && position.getMinWorkYears() != null
                    ? position.getMinWorkYears() : null;
            map.put(FlowKeys.NODE_DETAIL, String.format(
                    "初筛通过：年龄 %s 岁；学历 %s%s；工作年限 %s 年（要求≥%s 年）；岗位技能匹配达标",
                    candidate.getAge(), candidate.getEducation(),
                    Boolean.FALSE.equals(candidate.getFullTime()) ? "（非全日制）" : "（全日制）",
                    candidate.getWorkYears(), minYears == null ? "全局配置" : minYears));
        } else {
            map.put(FlowKeys.NODE_DETAIL, "初筛淘汰：" + result.getReason());
        }
        map.put(FlowKeys.LOGS, List.of("[硬性初筛] " + (result.isPassed() ? "通过" : "淘汰: " + result.getReason())));
        if (!result.isPassed()) {
            map.put(FlowKeys.REJECT_REASON, result.getReason());
            map.put(FlowKeys.NODE_PASSED, false);
        }
        return map;
    }

    private String nullSafe(String s) {
        return s == null ? "" : s;
    }
}
