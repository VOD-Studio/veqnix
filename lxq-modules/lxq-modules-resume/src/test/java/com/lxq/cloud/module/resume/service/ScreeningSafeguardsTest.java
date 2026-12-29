package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.Question;
import com.lxq.cloud.module.resume.graph.node.ExtractNode;
import com.lxq.cloud.module.resume.repository.QuestionRepository;
import com.lxq.cloud.module.resume.repository.ScoreRecordRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScreeningSafeguardsTest {
    @Test
    void incompleteProfileCannotBeTreatedAsQualified() {
        Candidate c = new Candidate();
        assertTrue(ExtractNode.incomplete(c));
        c.setAge(28);
        c.setEducation("本科");
        c.setTechStack("设计");
        c.setWorkYears(0);
        assertTrue(ExtractNode.incomplete(c));
        c.setFullTime(false);
        assertFalse(ExtractNode.incomplete(c));
        assertThrows(IllegalStateException.class, () -> new MockBackgroundCheckMcpClient().backgroundCheck(c));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "NaN", "-1", "101", "无有效分数", "9/10"})
    void invalidEvaluationDoesNotPersistScores(String response) {
        var ai = mock(AiService.class);
        when(ai.chatOrDefault(anyString(), anyString())).thenReturn(response);
        var records = mock(ScoreRecordRepository.class);
        var service = new ScoringService(ai, mock(RuleEngineService.class), records, Runnable::run);
        assertThrows(CompletionException.class, () -> service.scoreAll(new Candidate(), "test"));
        verifyNoInteractions(records);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "SCORE|NaN", "SCORE|-1", "SCORE|101", "SCORE|1\nSCORE|90"})
    void malformedExamResultsDoNotBecomeGrades(String response) {
        var ai = mock(AiService.class);
        var repo = mock(QuestionRepository.class);
        Question q = new Question();
        q.setAnswer("已回答");
        when(repo.findByFlowIdOrderByIdAsc("test")).thenReturn(List.of(q));
        when(ai.chatOrDefault(anyString(), anyString())).thenReturn(response);
        assertThrows(IllegalStateException.class, () -> new GradingService(ai, repo).gradeAll("test"));
        verify(repo, never()).saveAll(anyList());
    }
}
