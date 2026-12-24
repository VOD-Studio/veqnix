package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.Question;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.service.QuestionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 节点7：生成个性化面试题（2 编程题 + 3 案例分析题），关联候选人保存到 DB。
 */
@Component
@RequiredArgsConstructor
public class QuestionNode implements NodeAction {

    private final CandidateRepository candidateRepository;
    private final QuestionService questionService;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        Long candidateId = state.value(FlowKeys.CANDIDATE_ID, 0L).longValue();
        String flowId = state.value(FlowKeys.FLOW_ID, "");
        String jobLine = state.value(FlowKeys.JOB_LINE, "通用岗位");
        String weakPoints = state.value(FlowKeys.WEAK_POINTS, "");
        Candidate c = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new IllegalStateException("候选人不存在: " + candidateId));

        List<Question> questions = questionService.generate(c, flowId, jobLine, weakPoints);
        String detail = questions.stream()
                .map(q -> (Question.TYPE_CODING.equals(q.getType()) ? "[编程]" : "[案例]") + q.getContent())
                .collect(Collectors.joining("\n"));

        Map<String, Object> map = new HashMap<>();
        map.put(FlowKeys.NODE_DETAIL, "已生成 " + questions.size() + " 道面试题：\n" + detail);
        map.put(FlowKeys.LOGS, List.of("[生成面试题] " + questions.size() + " 道"));
        return map;
    }
}
