package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.ScoreRecord;
import com.lxq.cloud.module.resume.repository.ScoreRecordRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * 五维并行评分（5 路 Agent 并发）。
 * 只接受有效的模型评分，缺少评分时暂停筛选。
 */
@Service
public class ScoringService {

    private final AiService aiService;
    private final RuleEngineService ruleEngineService;
    private final ScoreRecordRepository scoreRecordRepository;
    private final Executor scoreExecutor;

    public ScoringService(AiService aiService,
                          RuleEngineService ruleEngineService,
                          ScoreRecordRepository scoreRecordRepository,
                          @Qualifier("scoreExecutor") Executor scoreExecutor) {
        this.aiService = aiService;
        this.ruleEngineService = ruleEngineService;
        this.scoreRecordRepository = scoreRecordRepository;
        this.scoreExecutor = scoreExecutor;
    }

    /**
     * 5 个维度并发评分并落库
     *
     * @return dimension -> score(0-10)
     */
    public Map<String, Double> scoreAll(Candidate candidate, String flowId) {
        if (aiService.isMock()) throw new IllegalStateException("未启用真实评分服务，需人工复核");
        Map<String, Double> weights = ruleEngineService.loadScoreWeights();
        Map<String, Supplier<ScoreRecord>> tasks = new LinkedHashMap<>();
        tasks.put(ScoreRecord.DIM_SKILL, () -> scoreSkill(candidate));
        tasks.put(ScoreRecord.DIM_COMMUNICATION, () -> scoreCommunication(candidate));
        tasks.put(ScoreRecord.DIM_STABILITY, () -> scoreStability(candidate));
        tasks.put(ScoreRecord.DIM_EDUCATION, () -> scoreEducation(candidate));
        tasks.put(ScoreRecord.DIM_PROJECT, () -> scoreProject(candidate));

        List<CompletableFuture<ScoreRecord>> futures = new ArrayList<>();
        for (Map.Entry<String, Supplier<ScoreRecord>> entry : tasks.entrySet()) {
            String dimension = entry.getKey();
            futures.add(CompletableFuture.supplyAsync(() -> {
                ScoreRecord record = entry.getValue().get();
                record.setFlowId(flowId);
                record.setCandidateId(candidate.getId());
                record.setDimension(dimension);
                record.setWeight(weights.getOrDefault(dimension, 0.2));
                return record;
            }, scoreExecutor));
        }
        List<ScoreRecord> records = futures.stream().map(CompletableFuture::join).toList();
        scoreRecordRepository.saveAll(records);

        Map<String, Double> scores = new LinkedHashMap<>();
        records.forEach(r -> scores.put(r.getDimension(), r.getScore()));
        return scores;
    }

    private ScoreRecord scoreSkill(Candidate c) {
        return aiScore("专业技能深度", "评估候选人的专业技能深度，只返回 0-10 的数字", c);
    }

    private ScoreRecord scoreCommunication(Candidate c) {
        return aiScore("沟通表达能力", "从项目/工作经历描述评估沟通表达能力，只返回 0-10 的数字", c);
    }

    private ScoreRecord scoreStability(Candidate c) {
        return aiScore("职业稳定性", "根据跳槽频率评估职业稳定性，只返回 0-10 的数字", c);
    }

    private ScoreRecord scoreEducation(Candidate c) {
        return aiScore("学历背景", "评估学校排名与专业对口度，只返回 0-10 的数字", c);
    }

    private ScoreRecord scoreProject(Candidate c) {
        return aiScore("项目复杂度", "评估项目复杂度与影响力，只返回 0-10 的数字", c);
    }

    private ScoreRecord aiScore(String dimension, String instruction, Candidate c) {
        String prompt = String.format("""
                你是资深面试官，请对候选人进行[%s]维度打分。
                要求：%s。
                候选人信息：姓名=%s，学历=%s(%s)，学校=%s，工作年限=%s年，
                技能=%s，工作经历=%s，项目经历=%s
                """, dimension, instruction, c.getName(), c.getEducation(),
                Boolean.TRUE.equals(c.getFullTime()) ? "全日制" : "非全日制",
                c.getSchool(), c.getWorkYears(), c.getTechStack(), c.getWorkExperience(), c.getProjectExperience());
        String answer = aiService.chatOrDefault(prompt, "");
        double score = parseScore(answer);
        return record(score, "AI 评分，原始输出: " + abbreviate(answer));
    }

    private double parseScore(String text) {
        try {
            String digits = text.trim();
            double v = Double.parseDouble(digits);
            if (!Double.isFinite(v) || v < 0 || v > 10) throw new NumberFormatException();
            return v;
        } catch (Exception e) {
            throw new IllegalStateException("评分不可用，需人工复核", e);
        }
    }

    private ScoreRecord record(double score, String comment) {
        ScoreRecord r = new ScoreRecord();
        r.setScore(Math.round(score * 10) / 10.0);
        r.setComment(comment);
        return r;
    }


    private String abbreviate(String s) {
        return s == null ? "" : s.substring(0, Math.min(50, s.length()));
    }
}
