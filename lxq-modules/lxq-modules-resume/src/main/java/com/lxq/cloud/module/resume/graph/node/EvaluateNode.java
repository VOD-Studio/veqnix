package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.JobPosition;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.repository.JobPositionRepository;
import com.lxq.cloud.module.resume.service.AiService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点3：深度评估（AI 复杂匹配）。
 * 结合岗位表的岗位要求（JD）与必需技能，评估候选人经历与岗位的隐含关联，
 * 输出匹配度（0-100）与简历薄弱点。
 */
@Component
@RequiredArgsConstructor
public class EvaluateNode implements NodeAction {

    private final CandidateRepository candidateRepository;
    private final JobPositionRepository jobPositionRepository;
    private final AiService aiService;

    @Override
    public Map<String, Object> apply(OverAllState state) {
        Long candidateId = state.value(FlowKeys.CANDIDATE_ID, 0L).longValue();
        Candidate c = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new IllegalStateException("候选人不存在: " + candidateId));

        // 岗位要求（JD）：岗位表命中启用岗位则带入评估
        JobPosition position = jobPositionRepository.findByName(
                        c.getTargetPosition() == null ? "" : c.getTargetPosition())
                .filter(p -> Boolean.TRUE.equals(p.getEnabled()))
                .orElse(null);
        String jd = position == null ? ""
                : ((position.getRequirements() == null ? "" : position.getRequirements())
                   + " 必需技能:" + (position.getRequiredSkills() == null ? "" : position.getRequiredSkills()));

        int matchScore;
        String weakPoints;
        if (aiService.isMock()) {
            // 模拟：技能命中 + 年限 + JD 关键词重合度
            int years = c.getWorkYears() == null ? 0 : c.getWorkYears();
            int skillHits = c.getTechStack() == null || c.getTechStack().isBlank()
                    ? 0 : c.getTechStack().split(",").length;
            String corpus = ((c.getTechStack() == null ? "" : c.getTechStack())
                    + (c.getRawText() == null ? "" : c.getRawText())).toLowerCase();
            long jdHits = jdKeywords(jd).stream().filter(k -> corpus.contains(k.toLowerCase())).count();
            matchScore = (int) Math.min(95, 45 + skillHits * 5 + Math.min(years, 10) * 2 + jdHits * 4);
            if (position != null && jdKeywords(jd).size() > 0 && jdHits * 2 < jdKeywords(jd).size()) {
                weakPoints = String.format("与岗位[%s]要求的核心能力匹配不足（JD 关键词命中 %d/%d），需重点考察岗位适配度",
                        c.getTargetPosition(), jdHits, jdKeywords(jd).size());
            } else {
                weakPoints = skillHits < 3 ? "技能栈描述偏少，需考察基础深度" : "高并发与系统设计经验待验证";
            }
        } else {
            String prompt = String.format("""
                    你是资深 HR 专家。对比候选人经历与岗位[%s]能力模型，评估隐含关联（项目复杂度、团队角色、行业匹配度）。
                    岗位要求（JD）：%s
                    候选人：学历=%s 学校=%s 年限=%s年 技能=%s 工作经历=%s 项目经历=%s
                    请判断候选人是否适合该岗位要求，输出格式（两行）：
                    SCORE|0到100的匹配度分数
                    WEAK|简历薄弱点（一句话）
                    """, c.getTargetPosition(), jd.isBlank() ? "（未配置，按通用能力模型评估）" : jd,
                    c.getEducation(), c.getSchool(), c.getWorkYears(),
                    c.getTechStack(), c.getWorkExperience(), c.getProjectExperience());
            String answer = aiService.chatOrDefault(prompt, "SCORE|70\nWEAK|待人工评估");
            matchScore = 70;
            weakPoints = "待人工评估";
            for (String line : answer.split("\n")) {
                if (line.startsWith("SCORE|")) {
                    try {
                        matchScore = (int) Double.parseDouble(line.substring(6).replaceAll("[^0-9.]", ""));
                    } catch (Exception ignored) {
                        // 保留默认分
                    }
                } else if (line.startsWith("WEAK|")) {
                    weakPoints = line.substring(5).trim();
                }
            }
        }

        Map<String, Object> map = new HashMap<>();
        map.put(FlowKeys.MATCH_SCORE, matchScore);
        map.put(FlowKeys.WEAK_POINTS, weakPoints);
        map.put(FlowKeys.NODE_DETAIL, String.format("匹配度 %d/100；薄弱点：%s%s",
                matchScore, weakPoints,
                position == null ? "" : "\n参考岗位要求：" + (position.getRequirements() == null ? "" : position.getRequirements())));
        map.put(FlowKeys.LOGS, List.of("[深度评估] 匹配度=" + matchScore + "，薄弱点=" + weakPoints));
        return map;
    }

    /** JD 关键词提取：必需技能 + JD 中的中英文词元 */
    private List<String> jdKeywords(String jd) {
        if (jd == null || jd.isBlank()) {
            return List.of();
        }
        return Arrays.stream(jd.split("[,，、;；\\s:：]+"))
                .map(String::trim)
                .filter(s -> s.length() >= 2 && s.length() <= 12)
                .distinct()
                .toList();
    }
}
