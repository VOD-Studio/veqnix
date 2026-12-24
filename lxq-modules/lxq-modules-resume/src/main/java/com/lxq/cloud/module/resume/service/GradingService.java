package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Question;
import com.lxq.cloud.module.resume.repository.QuestionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 笔试评分（判分 Agent）：主观题 AI 辅助批改（评分+评语），HR 可手动调整
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GradingService {

    private final AiService aiService;
    private final QuestionRepository questionRepository;

    /**
     * 批改某流程下所有已作答题目
     *
     * @return 笔试平均分（0-100）
     */
    public double gradeAll(String flowId) {
        List<Question> questions = questionRepository.findByFlowIdOrderByIdAsc(flowId);
        double total = 0;
        int graded = 0;
        for (Question q : questions) {
            if (q.getAnswer() == null || q.getAnswer().isBlank()) {
                q.setScore(0.0);
                q.setAiComment("未作答");
            } else if (aiService.isMock()) {
                mockGrade(q);
            } else {
                aiGrade(q);
            }
            total += q.getScore();
            graded++;
        }
        questionRepository.saveAll(questions);
        return graded == 0 ? 0 : Math.round(total / graded * 10) / 10.0;
    }

    private void mockGrade(Question q) {
        int len = q.getAnswer().length();
        boolean hasCode = q.getAnswer().contains("public") || q.getAnswer().contains("class")
                || q.getAnswer().contains("def ") || q.getAnswer().contains("=>");
        double score;
        String comment;
        if (Question.TYPE_CODING.equals(q.getType())) {
            score = hasCode ? (len > 200 ? 88 : 78) : 45;
            comment = hasCode ? "包含代码实现，结构完整（模拟批改）" : "缺少代码实现（模拟批改）";
        } else {
            score = len > 300 ? 85 : len > 150 ? 72 : 55;
            comment = "回答长度 " + len + " 字，" + (len > 150 ? "论述较充分" : "论述偏简略") + "（模拟批改）";
        }
        q.setScore(score);
        q.setAiComment(comment);
    }

    private void aiGrade(Question q) {
        String prompt = String.format("""
                你是面试官，请批改以下%s的回答。
                题目：%s
                回答：%s
                输出格式（严格遵守，两行）：
                SCORE|0到100的分数
                COMMENT|一句评语
                """, Question.TYPE_CODING.equals(q.getType()) ? "编程题" : "案例分析题",
                q.getContent(), q.getAnswer());
        String result = aiService.chatOrDefault(prompt, "SCORE|60\nCOMMENT|AI 批改异常，默认 60 分");
        double score = 60;
        String comment = "AI 批改";
        for (String line : result.split("\n")) {
            if (line.startsWith("SCORE|")) {
                try {
                    score = Math.max(0, Math.min(100, Double.parseDouble(
                            line.substring(6).replaceAll("[^0-9.]", "").trim())));
                } catch (Exception ignored) {
                    // 保留默认分
                }
            } else if (line.startsWith("COMMENT|")) {
                comment = line.substring(8).trim();
            }
        }
        q.setScore(score);
        q.setAiComment(comment);
    }
}
