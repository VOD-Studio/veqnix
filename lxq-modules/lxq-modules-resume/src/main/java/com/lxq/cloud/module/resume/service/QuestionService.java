package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.Question;
import com.lxq.cloud.module.resume.repository.QuestionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 个性化面试题生成（出题 Agent）：2 道编程题 + 3 道案例分析题
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QuestionService {

    private final AiService aiService;
    private final QuestionRepository questionRepository;

    /**
     * 生成并保存面试题
     *
     * @param candidate  候选人
     * @param flowId     流程 ID
     * @param jobLine    岗位线（如 "Java高级开发"）
     * @param weakPoints 深度评估指出的薄弱点
     */
    public List<Question> generate(Candidate candidate, String flowId, String jobLine, String weakPoints) {
        List<Question> questions = aiService.isMock()
                ? mockQuestions(candidate, jobLine)
                : aiQuestions(candidate, jobLine, weakPoints);
        questions.forEach(q -> {
            q.setFlowId(flowId);
            q.setCandidateId(candidate.getId());
        });
        return questionRepository.saveAll(questions);
    }

    private List<Question> mockQuestions(Candidate candidate, String jobLine) {
        List<Question> list = new ArrayList<>();
        list.add(build(Question.TYPE_CODING,
                "【编程题1】请实现一个线程安全的单例模式（懒加载），并说明为何这样实现能保证线程安全。"));
        list.add(build(Question.TYPE_CODING,
                "【编程题2】给定一个无序整数数组，找出其中和为目标值 target 的两个数的下标。要求时间复杂度优于 O(n²)，请写出代码并说明复杂度。"));
        list.add(build(Question.TYPE_CASE,
                String.format("【案例题1】你正在负责%s相关项目，线上接口响应时间突然从 50ms 上升到 2s，请描述你的排查思路与解决方案。", jobLine)));
        list.add(build(Question.TYPE_CASE,
                "【案例题2】设计一个支持每秒 10 万请求秒杀系统，重点说明库存一致性、限流与降级方案。"));
        list.add(build(Question.TYPE_CASE,
                String.format("【案例题3】结合你过往经历（%s），描述一次你主导的技术难点攻关过程，包括背景、方案选型与最终收益。",
                        abbreviate(candidate.getProjectExperience(), 60))));
        return list;
    }

    private List<Question> aiQuestions(Candidate candidate, String jobLine, String weakPoints) {
        String prompt = String.format("""
                你是资深面试官，请为应聘[%s]岗位的候选人生成面试题：2 道编程题 + 3 道案例分析题。
                候选人简历薄弱点：%s
                候选人技能：%s
                输出格式（严格遵守，每题一行，共 5 行）：
                CODING|题目内容
                CASE|题目内容
                """, jobLine, weakPoints, candidate.getTechStack());
        String answer = aiService.chatOrDefault(prompt, "");
        List<Question> list = new ArrayList<>();
        for (String line : answer.split("\n")) {
            String[] parts = line.split("\\|", 2);
            if (parts.length == 2 && !parts[1].isBlank()) {
                String type = parts[0].trim().toUpperCase().contains("CODING")
                        ? Question.TYPE_CODING : Question.TYPE_CASE;
                list.add(build(type, parts[1].trim()));
            }
        }
        // AI 输出不符合格式时降级为模板题
        if (list.size() < 5) {
            log.warn("AI 出题格式不符（{} 题），降级为模板题", list.size());
            return mockQuestions(candidate, jobLine);
        }
        return list.subList(0, 5);
    }

    private Question build(String type, String content) {
        Question q = new Question();
        q.setType(type);
        q.setContent(content);
        return q;
    }

    private String abbreviate(String s, int max) {
        if (s == null || s.isBlank()) {
            return "暂无";
        }
        return s.substring(0, Math.min(max, s.length()));
    }
}
