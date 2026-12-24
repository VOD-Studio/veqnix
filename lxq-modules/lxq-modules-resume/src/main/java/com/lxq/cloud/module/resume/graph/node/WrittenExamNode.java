package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.entity.Question;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.QuestionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点8：笔试作答（HITL）。
 * 图执行到该节点前挂起（interruptBefore），候选人提交完全部答案后
 * 由 POST /api/flow/{flowId}/exam/answers 自动触发恢复进入本节点（无需 HR 确认）。
 */
@Component
@RequiredArgsConstructor
public class WrittenExamNode implements NodeAction {

    private final QuestionRepository questionRepository;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        String flowId = state.value(FlowKeys.FLOW_ID, "");
        boolean humanConfirmed = state.value(FlowKeys.HUMAN_CONFIRMED, false);
        List<Question> questions = questionRepository.findByFlowIdOrderByIdAsc(flowId);
        long answered = questions.stream()
                .filter(q -> q.getAnswer() != null && !q.getAnswer().isBlank())
                .count();

        Map<String, Object> map = new HashMap<>();
        if (humanConfirmed && answered == questions.size() && !questions.isEmpty()) {
            map.put(FlowKeys.NODE_DETAIL,
                    String.format("候选人已完成作答：%d/%d 题，自动进入 AI 批改", answered, questions.size()));
            map.put(FlowKeys.LOGS, List.of("[笔试作答] 已作答 " + answered + "/" + questions.size() + "，自动恢复流程"));
        } else {
            // 理论上被 interruptBefore 挡住不会走到；防御性处理
            map.put(FlowKeys.NODE_PASSED, false);
            map.put(FlowKeys.NODE_DETAIL,
                    String.format("作答不完整：已作答 %d/%d", answered, questions.size()));
            map.put(FlowKeys.LOGS, List.of("[笔试作答] 作答不完整，流程终止"));
        }
        return map;
    }
}
