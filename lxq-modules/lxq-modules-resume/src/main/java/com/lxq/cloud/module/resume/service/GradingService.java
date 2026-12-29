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
        if (questions.isEmpty()) throw new IllegalStateException("笔试题目缺失，需人工复核");
        double total = 0;
        int graded = 0;
        for (Question q : questions) {
            if (q.getAnswer() == null || q.getAnswer().isBlank()) {
                q.setScore(0.0);
                q.setAiComment("未作答");
            } else if (aiService.isMock()) {
                throw new IllegalStateException("未启用真实批改服务，需人工复核");
            } else {
                aiGrade(q);
            }
            total += q.getScore();
            graded++;
        }
        questionRepository.saveAll(questions);
        return Math.round(total / graded * 10) / 10.0;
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
        String result = aiService.chatOrDefault(prompt, "");
        double score = Double.NaN;
        String comment = "AI 批改";
        for (String line : result.split("\n")) {
            if (line.startsWith("SCORE|")) {
                try {
                    if (!Double.isNaN(score)) throw new IllegalStateException("重复的笔试分数");
                    score = Double.parseDouble(line.substring(6).trim());
                } catch (Exception ignored) {
                    throw new IllegalStateException("无法解析笔试分数");
                }
            } else if (line.startsWith("COMMENT|")) {
                comment = line.substring(8).trim();
            }
        }
        if (!Double.isFinite(score) || score < 0 || score > 100) throw new IllegalStateException("批改结果无效，请人工复核");
        q.setScore(score);
        q.setAiComment(comment);
    }
}
