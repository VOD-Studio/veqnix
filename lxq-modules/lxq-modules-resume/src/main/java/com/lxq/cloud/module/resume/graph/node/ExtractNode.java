package com.lxq.cloud.module.resume.graph.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.graph.FlowKeys;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.repository.ResumeFileRepository;
import com.lxq.cloud.module.resume.service.ResumeExtractService;
import com.lxq.cloud.module.resume.service.ResumeParseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点1：简历上传与信息提取。
 * 解析附件文本 → 委托 ResumeExtractService 提取结构化字段 → 更新候选人。
 * 提取失败时允许前端手动补录（PUT /api/candidates/{id}），流程继续。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExtractNode implements NodeAction {

    private final CandidateRepository candidateRepository;
    private final ResumeFileRepository resumeFileRepository;
    private final ResumeParseService resumeParseService;
    private final ResumeExtractService resumeExtractService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public Map<String, Object> apply(OverAllState state) {
        Long candidateId = state.value(FlowKeys.CANDIDATE_ID, 0L).longValue();
        Candidate candidate = candidateRepository.findById(candidateId)
                .orElseThrow(() -> new IllegalStateException("候选人不存在: " + candidateId));

        // 1. 提取附件文本
        String rawText = resumeFileRepository.findFirstByCandidateIdOrderByIdAsc(candidateId)
                .map(f -> resumeParseService.extractText(f.getFilePath(), f.getFileType()))
                .orElse("");
        String text = resumeExtractService.normalizeRawText(rawText);
        candidate.setRawText(text);

        // 2. AI / 确定性分段高保真提取结构化字段
        boolean needsReview = false;
        Map<String, Object> extracted = Map.of();
        if (!text.isBlank()) {
            extracted = resumeExtractService.extractStructured(text);
            resumeExtractService.applyToCandidate(candidate, extracted, false);
        }

        // 不把未识别的字段转成候选人事实。资料不足时使用现有人工确认断点。
        needsReview = text.isBlank() || extracted.isEmpty() || incomplete(candidate);
        candidate.setExtractStatus(needsReview ? "FAILED" : "SUCCESS");
        if (candidate.getSchool() != null && candidate.getDoubleFirstClass() == null) {
            candidate.setDoubleFirstClass(resumeExtractService.isDoubleFirstClassSchool(candidate.getSchool()));
        }
        candidateRepository.save(candidate);

        // 4. 简历提取的姓名/手机/邮箱与表单填写不一致 → 走人工确认分支
        List<Map<String, String>> conflicts = findConflicts(candidate, extracted);

        String detail = buildDetail(candidate, text, needsReview);
        Map<String, Object> result = new HashMap<>();
        result.put(FlowKeys.RESUME_TEXT, text);
        result.put(FlowKeys.PROFILE, toProfile(candidate));
        if (needsReview || !conflicts.isEmpty()) {
            result.put(FlowKeys.EXTRACT_MISMATCH, true);
            try {
                detail += "\nCONFLICTS:" + objectMapper.writeValueAsString(conflicts);
            } catch (Exception ignored) {
                // 序列化失败不影响主流程
            }
            result.put(FlowKeys.LOGS, List.of(needsReview ? "[简历解析] 资料不足，等待补录" : "[简历解析] 提取信息与表单填写存在 " + conflicts.size() + " 处不一致，等待人工确认"));
        } else {
            result.put(FlowKeys.EXTRACT_MISMATCH, false);
            result.put(FlowKeys.LOGS, List.of("[简历解析] " + (needsReview ? "关键字段缺失，待核实（支持人工补录）" : "提取成功，与表单信息一致")));
        }
        result.put(FlowKeys.NODE_DETAIL, detail);
        return result;
    }

    /** 比对表单填写值与简历提取值（仅比较提取到且不一致的字段） */
    private List<Map<String, String>> findConflicts(Candidate c, Map<String, Object> extracted) {
        List<Map<String, String>> conflicts = new java.util.ArrayList<>();
        addConflict(conflicts, "name", "姓名", c.getName(), extracted.get("name"));
        addConflict(conflicts, "phone", "手机号", c.getPhone(), extracted.get("phone"));
        addConflict(conflicts, "email", "邮箱", c.getEmail(), extracted.get("email"));
        return conflicts;
    }

    private void addConflict(List<Map<String, String>> conflicts, String field, String label,
                             String formValue, Object extractedValue) {
        String ev = extractedValue == null ? "" : String.valueOf(extractedValue).trim();
        if (!ev.isBlank() && formValue != null && !formValue.trim().equalsIgnoreCase(ev)) {
            conflicts.add(Map.of("field", field, "label", label,
                    "formValue", formValue.trim(), "extractedValue", ev));
        }
    }

    public static boolean incomplete(Candidate c) {
        return c.getAge() == null || c.getEducation() == null || c.getEducation().isBlank()
                || c.getFullTime() == null || c.getWorkYears() == null || c.getTechStack() == null || c.getTechStack().isBlank();
    }

    private Map<String, Object> toProfile(Candidate c) {
        Map<String, Object> profile = new HashMap<>();
        profile.put("name", c.getName());
        profile.put("age", c.getAge());
        profile.put("school", c.getSchool());
        profile.put("education", c.getEducation());
        profile.put("fullTime", c.getFullTime());
        profile.put("techStack", c.getTechStack());
        profile.put("workYears", c.getWorkYears());
        profile.put("doubleFirstClass", c.getDoubleFirstClass());
        profile.put("targetPosition", c.getTargetPosition());
        profile.put("positionCategory", c.getPositionCategory());
        return profile;
    }

    private String buildDetail(Candidate c, String text, boolean needsReview) {
        return String.format(
                "简历文本 %d 字；提取结果：姓名=%s 年龄=%s 学校=%s 学历=%s%s 工作年限=%s年 技能=%s%s",
                text == null ? 0 : text.length(), c.getName(), c.getAge(), c.getSchool(),
                c.getEducation(), Boolean.TRUE.equals(c.getFullTime()) ? "(全日制)" : c.getFullTime() == null ? "(待核实)" : "(非全日制)",
                c.getWorkYears(), c.getTechStack(),
                needsReview ? "；部分字段缺失待核实，可通过 PUT /api/candidates/{id} 人工补录" : "");
    }
}
