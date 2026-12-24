package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.service.McpClientService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点11：背景调查。调用外部背调服务（MCP 客户端接口，默认模拟实现）。
 */
@Component
@RequiredArgsConstructor
public class BackgroundCheckNode implements NodeAction {

    private final CandidateRepository candidateRepository;
    private final McpClientService mcpClientService;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        Long candidateId = state.value(FlowKeys.CANDIDATE_ID, 0L).longValue();
        Candidate c = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new IllegalStateException("候选人不存在: " + candidateId));

        String result = mcpClientService.backgroundCheck(c);
        boolean passed = result.startsWith("PASS");

        Map<String, Object> map = new HashMap<>();
        map.put(FlowKeys.BG_RESULT, result);
        map.put(FlowKeys.NODE_DETAIL, "背调结果：" + result);
        map.put(FlowKeys.LOGS, List.of("[背景调查] " + result));
        if (!passed) {
            map.put(FlowKeys.REJECT_REASON, "背景调查未通过：" + result);
            map.put(FlowKeys.NODE_PASSED, false);
        }
        return map;
    }
}
