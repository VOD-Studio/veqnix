package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.JobPosition;
import com.lxq.cloud.module.resume.entity.RuleConfig;
import com.lxq.cloud.module.resume.repository.RuleConfigRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 硬性条件初筛规则引擎（条件求值器）。
 * 规则全部来自 rule_config 表，支持动态修改；
 * 核心评估逻辑 {@link #evaluate(Candidate, Map)} 为纯函数，便于单元测试。
 */
@Service
@RequiredArgsConstructor
public class RuleEngineService {

    private final RuleConfigRepository ruleConfigRepository;

    /** 学历等级排序 */
    private static final List<String> EDUCATION_ORDER = List.of("其他", "大专", "本科", "硕士", "博士");

    /**
     * 从 DB 加载规则并评估候选人
     */
    public RuleResult evaluate(Candidate candidate) {
        return evaluate(candidate, (JobPosition) null);
    }

    /**
     * 从 DB 加载规则并评估候选人（带岗位配置：必需技能/最低年限/类别以岗位表为准）
     */
    public RuleResult evaluate(Candidate candidate, JobPosition position) {
        Map<String, String> rules = ruleConfigRepository.findAll().stream()
                .filter(r -> Boolean.TRUE.equals(r.getEnabled()))
                .collect(Collectors.toMap(RuleConfig::getRuleKey, RuleConfig::getRuleValue, (a, b) -> a));
        return evaluate(candidate, rules, position);
    }

    /**
     * 纯函数评估：按需求规定的 5 条淘汰规则顺序执行
     *
     * @param candidate 候选人
     * @param rules     规则 key -> value
     * @return 评估结果
     */
    public RuleResult evaluate(Candidate candidate, Map<String, String> rules) {
        return evaluate(candidate, rules, null);
    }

    /**
     * 纯函数评估（岗位配置优先）：岗位表中的类别/必需技能/最低年限覆盖 rule_config 全局配置
     */
    public RuleResult evaluate(Candidate candidate, Map<String, String> rules, JobPosition position) {
        String category = position != null && position.getCategory() != null && !position.getCategory().isBlank()
                ? position.getCategory() : nullSafe(candidate.getPositionCategory());
        boolean isIt = "IT".equalsIgnoreCase(category);

        // 规则1：年龄 > 上限 且岗位为 IT 技术类 → 淘汰
        int ageLimit = getInt(rules, "filter.age.limit", 35);
        if (isIt && candidate.getAge() != null && candidate.getAge() > ageLimit) {
            return RuleResult.reject(
                    String.format("年龄 %d 超过 IT 技术岗上限 %d 岁", candidate.getAge(), ageLimit),
                    "reject-age");
        }

        // 规则2：学历非全日制本科以下 → 淘汰
        String minEducation = rules.getOrDefault("filter.education.min", "本科");
        boolean fullTimeRequired = Boolean.parseBoolean(rules.getOrDefault("filter.fulltime.required", "true"));
        int candidateEduRank = educationRank(candidate.getEducation());
        int minEduRank = educationRank(minEducation);
        if (candidateEduRank < minEduRank) {
            return RuleResult.reject(
                    String.format("学历[%s]低于最低要求[%s]", nullSafe(candidate.getEducation()), minEducation),
                    "reject-general");
        }
        if (fullTimeRequired && candidateEduRank >= minEduRank && Boolean.FALSE.equals(candidate.getFullTime())) {
            return RuleResult.reject("学历非全日制，不符合要求", "reject-general");
        }

        // 规则3：岗位技能匹配度过低 → 淘汰。
        // 必需技能：岗位表 requiredSkills 优先；未配置则兜底 rule_config 的 skills.<岗位关键词>（取最长命中），
        // 候选人掌握的必需技能占比达到 filter.skill.match.ratio（默认 40%）即通过
        String positionName = nullSafe(candidate.getTargetPosition()).toLowerCase();
        List<String> required;
        if (position != null && position.getRequiredSkills() != null && !position.getRequiredSkills().isBlank()) {
            required = Arrays.stream(position.getRequiredSkills().split(",")).map(String::trim)
                    .filter(s -> !s.isEmpty()).toList();
        } else {
            required = rules.entrySet().stream()
                    .filter(e -> e.getKey().startsWith("skills."))
                    .filter(e -> positionName.contains(e.getKey().substring("skills.".length()).toLowerCase()))
                    .max(java.util.Comparator.comparingInt(e -> e.getKey().length()))
                    .map(e -> Arrays.stream(e.getValue().split(",")).map(String::trim)
                            .filter(s -> !s.isEmpty()).toList())
                    .orElse(List.of());
        }
        if (!required.isEmpty()) {
            List<String> hit = required.stream().filter(s -> hasSkill(candidate, s)).toList();
            double ratio = hit.size() / (double) required.size();
            double minRatio = parseDouble(rules.get("filter.skill.match.ratio"), 0.4);
            if (ratio < minRatio) {
                List<String> missing = required.stream().filter(s -> !hit.contains(s)).toList();
                return RuleResult.reject(String.format(
                        "岗位技能匹配度过低：岗位[%s]要求 %s，候选人仅掌握 %s（%.0f%%，要求≥%.0f%%）；缺失 %s",
                        candidate.getTargetPosition(), String.join("/", required),
                        hit.isEmpty() ? "无" : String.join("/", hit),
                        ratio * 100, minRatio * 100, String.join("/", missing)), "reject-general");
            }
        }

        // 规则4：工作年限不足 → 淘汰（岗位表最低年限优先）
        int minYears = position != null && position.getMinWorkYears() != null
                ? position.getMinWorkYears()
                : getInt(rules, "filter.workyears.min", 3);
        if (candidate.getWorkYears() != null && candidate.getWorkYears() < minYears) {
            return RuleResult.reject(
                    String.format("工作年限 %d 年低于最低要求 %d 年", candidate.getWorkYears(), minYears),
                    "reject-general");
        }

        // 规则5：非双一流且岗位为高级专家 → 淘汰
        boolean expertRequiresDfc = Boolean.parseBoolean(rules.getOrDefault("filter.expert.doubleFirstClass", "true"));
        if (expertRequiresDfc && isExpertPosition(candidate.getTargetPosition(), rules)
                && !Boolean.TRUE.equals(candidate.getDoubleFirstClass())) {
            return RuleResult.reject("高级专家岗位要求双一流院校毕业", "reject-general");
        }

        return RuleResult.pass();
    }

    private boolean isExpertPosition(String targetPosition, Map<String, String> rules) {
        if (targetPosition == null) {
            return false;
        }
        String keywords = rules.getOrDefault("expert.position.keywords", "高级专家,架构师");
        return Arrays.stream(keywords.split(",")).map(String::trim).anyMatch(targetPosition::contains);
    }

    private boolean hasSkill(Candidate candidate, String skill) {
        String tech = nullSafe(candidate.getTechStack()) + nullSafe(candidate.getRawText());
        return tech.toLowerCase().contains(skill.toLowerCase());
    }

    private int educationRank(String education) {
        int idx = EDUCATION_ORDER.indexOf(nullSafe(education));
        return idx < 0 ? 0 : idx;
    }

    private int getInt(Map<String, String> rules, String key, int defaultValue) {
        try {
            return Integer.parseInt(rules.getOrDefault(key, String.valueOf(defaultValue)).trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private String nullSafe(String s) {
        return s == null ? "" : s;
    }

    /**
     * 读取评分权重（weight.SKILL 等），供评分汇总使用
     */
    public Map<String, Double> loadScoreWeights() {
        Map<String, String> rules = ruleConfigRepository.findAll().stream()
                .filter(r -> Boolean.TRUE.equals(r.getEnabled()))
                .collect(Collectors.toMap(RuleConfig::getRuleKey, RuleConfig::getRuleValue, (a, b) -> a));
        return loadScoreWeights(rules);
    }

    public Map<String, Double> loadScoreWeights(Map<String, String> rules) {
        Map<String, Double> weights = new HashMap<>();
        rules.forEach((k, v) -> {
            if (k.startsWith("weight.")) {
                try {
                    weights.put(k.substring("weight.".length()), Double.parseDouble(v.trim()));
                } catch (NumberFormatException ignored) {
                    // 非法权重忽略
                }
            }
        });
        return weights;
    }

    /**
     * 按分数映射等级（grade.S/A/B/C 阈值）
     */
    public String mapGrade(double finalScore, Map<String, String> rules) {
        Map<String, Double> thresholds = new HashMap<>();
        for (String g : List.of("S", "A", "B", "C")) {
            thresholds.put(g, parseDouble(rules.get("grade." + g), Map.of("S", 90d, "A", 80d, "B", 70d, "C", 60d).get(g)));
        }
        if (finalScore >= thresholds.get("S")) {
            return "S";
        }
        if (finalScore >= thresholds.get("A")) {
            return "A";
        }
        if (finalScore >= thresholds.get("B")) {
            return "B";
        }
        if (finalScore >= thresholds.get("C")) {
            return "C";
        }
        return "D";
    }

    /** 等级是否达到通过线 */
    public boolean isPassGrade(String grade, Map<String, String> rules) {
        List<String> order = List.of("D", "C", "B", "A", "S");
        String passGrade = rules.getOrDefault("decision.pass.grade", "B");
        return order.indexOf(grade) >= order.indexOf(passGrade);
    }

    private double parseDouble(String v, double defaultValue) {
        try {
            return v == null ? defaultValue : Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
