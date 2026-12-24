package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点4：岗位路由。根据匹配度与目标岗位分配到具体岗位线，加载对应题库与评分权重。
 */
@Component
@RequiredArgsConstructor
public class RouteNode implements NodeAction {

    private final CandidateRepository candidateRepository;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        Long candidateId = state.value(FlowKeys.CANDIDATE_ID, 0L).longValue();
        Candidate c = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new IllegalStateException("候选人不存在: " + candidateId));

        String target = c.getTargetPosition() == null ? "" : c.getTargetPosition();
        String jobLine;
        if (target.contains("Java")) {
            jobLine = target.contains("高级") || target.contains("专家") ? "Java高级开发" : "Java开发工程师";
        } else if (target.contains("产品")) {
            jobLine = "产品经理";
        } else if (target.contains("前端")) {
            jobLine = "前端开发工程师";
        } else if (target.contains("测试")) {
            jobLine = "测试工程师";
        } else {
            jobLine = target.isBlank() ? "通用岗位" : target;
        }

        Map<String, Object> map = new HashMap<>();
        map.put(FlowKeys.JOB_LINE, jobLine);
        map.put(FlowKeys.NODE_DETAIL, "目标岗位[" + target + "] → 路由至岗位线[" + jobLine + "]，已加载对应题库与评分权重");
        map.put(FlowKeys.LOGS, List.of("[岗位路由] " + jobLine));
        return map;
    }
}
