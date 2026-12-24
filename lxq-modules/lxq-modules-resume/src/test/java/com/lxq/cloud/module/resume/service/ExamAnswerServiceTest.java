package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.FlowInstance;
import com.lxq.cloud.module.resume.entity.Question;
import com.lxq.cloud.module.resume.graph.FlowNodes;
import com.lxq.cloud.module.resume.repository.FlowInstanceRepository;
import com.lxq.cloud.module.resume.repository.QuestionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExamAnswerServiceTest {

    private final FlowInstanceRepository flows = mock(FlowInstanceRepository.class);
    private final QuestionRepository questions = mock(QuestionRepository.class);
    private final ExamAnswerService service = new ExamAnswerService(flows, questions);
    private final FlowInstance flow = new FlowInstance();
    private final Question first = question(1L);
    private final Question second = question(2L);

    @BeforeEach
    void setUp() {
        flow.setFlowId("f");
        flow.setStatus(FlowInstance.STATUS_WAITING_HUMAN);
        flow.setCurrentNode(FlowNodes.HITL_NODE);
        when(flows.findByFlowIdForUpdate("f")).thenReturn(Optional.of(flow));
        when(questions.findByFlowIdOrderByIdAsc("f")).thenReturn(List.of(first, second));
        when(questions.saveAll(anyIterable())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void completeDraftDoesNotSubmitTheExam() {
        service.saveDraft("f", List.of(answer(1, "甲"), answer(2, "乙")));
        assertEquals("乙", second.getAnswer());
        assertEquals(FlowInstance.STATUS_WAITING_HUMAN, flow.getStatus());
        verify(flows, never()).save(any());
    }

    @Test
    void draftOnlyTouchesTheGivenQuestionsAndCanBeCleared() {
        first.setAnswer("旧");
        service.saveDraft("f", List.of(answer(2, "乙")));
        assertEquals("旧", first.getAnswer());
        service.saveDraft("f", List.of(answer(1, null)));
        assertEquals("", first.getAnswer());
    }

    @Test
    void submitUsesEarlierDraftsAndClosesTheExam() {
        service.saveDraft("f", List.of(answer(1, "甲")));
        assertFalse(service.submit("f", List.of()));
        assertTrue(service.submit("f", List.of(answer(2, "乙"))));
        assertEquals(FlowInstance.STATUS_RUNNING, flow.getStatus());

        assertThrows(IllegalStateException.class, () -> service.saveDraft("f", List.of(answer(1, "改"))));
        assertThrows(IllegalStateException.class, () -> service.submit("f", List.of(answer(1, "改"))));
        assertEquals("甲", first.getAnswer());
    }

    @Test
    void rejectsOtherWaitingStepsForeignQuestionsAndOversizedAnswers() {
        assertThrows(IllegalArgumentException.class, () -> service.saveDraft("f", List.of(answer(9, "x"))));
        assertThrows(IllegalArgumentException.class, () -> service.saveDraft("f", List.of(answer(1, "x".repeat(50_001)))));
        flow.setCurrentNode(FlowNodes.HITL_EXTRACT_NODE);
        assertThrows(IllegalStateException.class, () -> service.saveDraft("f", List.of(answer(1, "x"))));
        verify(questions, never()).saveAll(anyIterable());
    }

    private static Map<String, Object> answer(long id, String text) {
        Map<String, Object> item = new HashMap<>();
        item.put("questionId", id);
        item.put("answer", text);
        return item;
    }

    private static Question question(Long id) {
        Question question = new Question();
        question.setId(id);
        question.setFlowId("f");
        return question;
    }
}
