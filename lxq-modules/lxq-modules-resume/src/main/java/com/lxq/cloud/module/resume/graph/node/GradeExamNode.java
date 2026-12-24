package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.entity.Question;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.QuestionRepository;
import com.lxq.cloud.module.resume.service.GradingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 节点9：笔试 AI 评分。逐题给出分数与评语，供下一步 HR 人工确认/调整。
 */
@Component
@RequiredArgsConstructor
public class GradeExamNode implements NodeAction {

    private final GradingService gradingService;
    private final QuestionRepository questionRepository;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        String flowId = state.value(FlowKeys.FLOW_ID, "");
        double examScore = gradingService.gradeAll(flowId);
        List<Question> questions = questionRepository.findByFlowIdOrderByIdAsc(flowId);

        String detail = "AI 批改完成（待 HR 确认，可修改）：\n" + questions.stream()
                .map(q -> String.format("第%d题[%s] %.0f分 — %s",
                        questions.indexOf(q) + 1,
                        Question.TYPE_CODING.equals(q.getType()) ? "编程" : "案例",
                        q.getScore(), q.getAiComment()))
                .collect(Collectors.joining("\n"));

        Map<String, Object> map = new HashMap<>();
        map.put(FlowKeys.EXAM_SCORE, examScore);
        map.put(FlowKeys.NODE_DETAIL, detail);
        map.put(FlowKeys.LOGS, List.of("[笔试AI评分] 平均分=" + examScore));
        return map;
    }
}
