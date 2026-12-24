package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.ScoreRecord;
import com.lxq.cloud.module.resume.repository.RuleConfigRepository;
import com.lxq.cloud.module.resume.repository.ScoreRecordRepository;
import com.lxq.cloud.module.resume.entity.RuleConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
 * mock 模式使用确定性启发式规则；真实模式由大模型打分（仅返回 0-10 数字）。
 */
@Slf4j
@Service
public class ScoringService {

    private final AiService aiService;
    private final RuleEngineService ruleEngineService;
    private final RuleConfigRepository ruleConfigRepository;
    private final ScoreRecordRepository scoreRecordRepository;
    private final Executor scoreExecutor;

    private static final List<String> SKILL_KEYWORDS = List.of(
            "Java", "Spring", "MySQL", "Redis", "Kafka", "Docker", "Kubernetes", "微服务", "分布式", "JVM");

    public ScoringService(AiService aiService,
                          RuleEngineService ruleEngineService,
                          RuleConfigRepository ruleConfigRepository,
                          ScoreRecordRepository scoreRecordRepository,
                          @Qualifier("scoreExecutor") Executor scoreExecutor) {
        this.aiService = aiService;
        this.ruleEngineService = ruleEngineService;
        this.ruleConfigRepository = ruleConfigRepository;
        this.scoreRecordRepository = scoreRecordRepository;
        this.scoreExecutor = scoreExecutor;
    }

    /**
     * 5 个维度并发评分并落库
     *
     * @return dimension -> score(0-10)
     */
    public Map<String, Double> scoreAll(Candidate candidate, String flowId) {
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

    /** 专业技能深度：技能关键词命中数 */
    private ScoreRecord scoreSkill(Candidate c) {
        if (!aiService.isMock()) {
            return aiScore("专业技能深度", "评估候选人的专业技能深度，只返回 0-10 的数字", c);
        }
        String text = nullToEmpty(c.getTechStack()) + nullToEmpty(c.getRawText());
        long hits = SKILL_KEYWORDS.stream().filter(k -> text.toLowerCase().contains(k.toLowerCase())).count();
        double score = Math.min(10, 4 + hits * 0.8);
        return record(score, "命中技能关键词 " + hits + " 个（模拟评分）");
    }

    /** 沟通表达能力：项目描述的条理性（文本长度近似） */
    private ScoreRecord scoreCommunication(Candidate c) {
        if (!aiService.isMock()) {
            return aiScore("沟通表达能力", "从项目/工作经历描述评估沟通表达能力，只返回 0-10 的数字", c);
        }
        int len = nullToEmpty(c.getProjectExperience()).length() + nullToEmpty(c.getWorkExperience()).length();
        double score = len > 400 ? 8.5 : len > 200 ? 7 : len > 80 ? 6 : 5;
        return record(score, "经历描述长度 " + len + " 字（模拟评分）");
    }

    /** 职业稳定性：跳槽频率（工作经历中公司数近似） */
    private ScoreRecord scoreStability(Candidate c) {
        if (!aiService.isMock()) {
            return aiScore("职业稳定性", "根据跳槽频率评估职业稳定性，只返回 0-10 的数字", c);
        }
        String exp = nullToEmpty(c.getWorkExperience());
        long companies = exp.lines().filter(l -> l.contains("公司") || l.contains("有限")).count();
        int years = c.getWorkYears() == null ? 3 : c.getWorkYears();
        double perYear = years == 0 ? companies : (double) companies / years;
        double score = Math.max(2, 9 - perYear * 6);
        return record(score, "约 " + companies + " 段工作经历 / " + years + " 年（模拟评分）");
    }

    /** 学历背景含金量 */
    private ScoreRecord scoreEducation(Candidate c) {
        if (!aiService.isMock()) {
            return aiScore("学历背景", "评估学校排名与专业对口度，只返回 0-10 的数字", c);
        }
        double base = switch (nullToEmpty(c.getEducation())) {
            case "博士" -> 10;
            case "硕士" -> 8;
            case "本科" -> 6;
            case "大专" -> 3;
            default -> 2;
        };
        if (Boolean.TRUE.equals(c.getDoubleFirstClass())) {
            base = Math.min(10, base + 1.5);
        }
        return record(base, "学历[" + c.getEducation() + "] 双一流=" + c.getDoubleFirstClass() + "（模拟评分）");
    }

    /** 项目复杂度与影响力 */
    private ScoreRecord scoreProject(Candidate c) {
        if (!aiService.isMock()) {
            return aiScore("项目复杂度", "评估项目复杂度与影响力，只返回 0-10 的数字", c);
        }
        String proj = nullToEmpty(c.getProjectExperience());
        long keywords = List.of("高并发", "分布式", "架构", "优化", "千万", "亿级", "核心", "主导")
                .stream().filter(proj::contains).count();
        double score = Math.min(10, 5 + keywords);
        return record(score, "命中复杂度关键词 " + keywords + " 个（模拟评分）");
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
        String answer = aiService.chatOrDefault(prompt, "6");
        double score = parseScore(answer);
        return record(score, "AI 评分，原始输出: " + abbreviate(answer));
    }

    private double parseScore(String text) {
        try {
            String digits = text.replaceAll("[^0-9.]", " ").trim().split("\\s+")[0];
            double v = Double.parseDouble(digits);
            return Math.max(0, Math.min(10, v));
        } catch (Exception e) {
            return 6;
        }
    }

    private ScoreRecord record(double score, String comment) {
        ScoreRecord r = new ScoreRecord();
        r.setScore(Math.round(score * 10) / 10.0);
        r.setComment(comment);
        return r;
    }

    private String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private String abbreviate(String s) {
        return s == null ? "" : s.substring(0, Math.min(50, s.length()));
    }
}
