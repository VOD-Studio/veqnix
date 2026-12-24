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
 * 节点：信息确认（HITL）。
 * 仅当简历提取的姓名/手机/邮箱与表单填写不一致时，流程路由到本节点前挂起；
 * 用户在前端逐项选择「以表单为准 / 以简历为准」并确认后
 * （POST /api/flow/{flowId}/extract/confirm）恢复执行，本节点以确认后的候选人数据重建画像。
 */
@Component
@RequiredArgsConstructor
public class ConfirmExtractNode implements NodeAction {

    private final CandidateRepository candidateRepository;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        Long candidateId = state.value(FlowKeys.CANDIDATE_ID, 0L).longValue();
        Candidate c = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new IllegalStateException("候选人不存在: " + candidateId));
        boolean confirmed = state.value(FlowKeys.EXTRACT_CONFIRMED, false);

        Map<String, Object> map = new HashMap<>();
        if (!confirmed) {
            map.put(FlowKeys.NODE_PASSED, false);
            map.put(FlowKeys.NODE_DETAIL, "信息未经人工确认");
            map.put(FlowKeys.LOGS, List.of("[信息确认] 未确认，流程终止"));
            return map;
        }
        // 以确认后的候选人数据重建画像，供后续节点使用
        Map<String, Object> profile = new HashMap<>();
        profile.put("name", c.getName());
        profile.put("age", c.getAge());
        profile.put("school", c.getSchool());
        profile.put("education", c.getEducation());
        profile.put("fullTime", c.getFullTime());
        profile.put("techStack", c.getTechStack());
        profile.put("workYears", c.getWorkYears());
        profile.put("doubleFirstClass", c.getDoubleFirstClass());
        profile.put("targetPosition", c.getTargetPosition());
        profile.put("positionCategory", c.getPositionCategory());
        map.put(FlowKeys.PROFILE, profile);
        map.put(FlowKeys.NODE_DETAIL,
                String.format("信息已人工确认：姓名=%s 手机=%s 邮箱=%s", c.getName(), c.getPhone(), c.getEmail()));
        map.put(FlowKeys.LOGS, List.of("[信息确认] 用户已确认候选人信息"));
        return map;
    }
}
