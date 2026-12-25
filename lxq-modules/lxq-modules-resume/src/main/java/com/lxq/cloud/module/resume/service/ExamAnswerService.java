package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.FlowInstance;
import com.lxq.cloud.module.resume.entity.Question;
import com.lxq.cloud.module.resume.graph.FlowNodes;
import com.lxq.cloud.module.resume.repository.FlowInstanceRepository;
import com.lxq.cloud.module.resume.repository.QuestionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 笔试作答的保存与提交。两者都先锁定流程，交卷后不再接受任何改动。
 */
@Service
@RequiredArgsConstructor
public class ExamAnswerService {

    private static final int MAX_ANSWER_LENGTH = 50_000;

    private final FlowInstanceRepository flowInstanceRepository;
    private final QuestionRepository questionRepository;

    /** 保存未交卷的作答，答满也不会恢复流程。 */
    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public void saveDraft(String flowId, List<Map<String, Object>> answers) {
        lockWaitingExam(flowId);
        write(flowId, answers);
    }

    /**
     * 提交作答，全部答完时把流程改为运行中。
     *
     * @return 是否已全部答完，调用方需在本事务提交后恢复流程
     */
    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public boolean submit(String flowId, List<Map<String, Object>> answers) {
        FlowInstance flow = lockWaitingExam(flowId);
        List<Question> questions = write(flowId, answers);
        boolean complete = !questions.isEmpty() && questions.stream()
                .allMatch(q -> q.getAnswer() != null && !q.getAnswer().isBlank());
        if (complete) {
            flow.setStatus(FlowInstance.STATUS_RUNNING);
            flowInstanceRepository.save(flow);
        }
        return complete;
    }

    private FlowInstance lockWaitingExam(String flowId) {
        FlowInstance flow = flowInstanceRepository.findByFlowIdForUpdate(flowId)
                .orElseThrow(() -> new IllegalArgumentException("流程不存在: " + flowId));
        if (!FlowInstance.STATUS_WAITING_HUMAN.equals(flow.getStatus())
                || !FlowNodes.HITL_NODE.equals(flow.getCurrentNode())) {
            throw new IllegalStateException("笔试已提交或尚未开始，不能修改作答");
        }
        return flow;
    }

    private List<Question> write(String flowId, List<Map<String, Object>> answers) {
        List<Question> questions = questionRepository.findByFlowIdOrderByIdAsc(flowId);
        Map<Long, Question> byId = questions.stream().collect(Collectors.toMap(Question::getId, Function.identity()));
        for (Map<String, Object> item : answers) {
            Long questionId = Long.valueOf(String.valueOf(item.get("questionId")));
            Question question = byId.get(questionId);
            if (question == null) {
                throw new IllegalArgumentException("题目不存在或不属于该流程: " + questionId);
            }
            Object value = item.get("answer");
            String answer = value == null ? "" : String.valueOf(value);
            if (answer.length() > MAX_ANSWER_LENGTH) {
                throw new IllegalArgumentException("每题作答不能超过" + MAX_ANSWER_LENGTH + "个字符");
            }
            question.setAnswer(answer);
        }
        return questionRepository.saveAll(questions);
    }
}
