package com.lxq.cloud.module.resume.controller;

import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.InnerAuth;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/** AI Agent 的简历内部适配层；普通用户只能访问稳定账号ID或绑定邮箱对应的简历。 */
@RestController
@RequestMapping("/api/candidates/agent")
@RequiredArgsConstructor
public class ResumeAgentController
{
    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Pattern EMAIL = Pattern.compile("^[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+$");

    private final CandidateRepository repository;
    private final ApplicationEventPublisher eventPublisher;

    @InnerAuth(isUser = true)
    @GetMapping("/{targetUserId}")
    public R<List<Map<String, Object>>> list(@PathVariable Long targetUserId,
                                             @RequestParam("email") String email)
    {
        checkAccess(targetUserId);
        List<Candidate> candidates = email == null || email.isBlank()
                ? repository.findByOwnerUserId(targetUserId)
                : repository.findByOwnerUserIdOrEmailIgnoreCase(targetUserId, email);
        return R.ok(candidates.stream().map(this::safeView).toList());
    }

    @InnerAuth(isUser = true)
    @Log(title = "AI修改个人简历", businessType = BusinessType.UPDATE)
    @PutMapping("/{targetUserId}/{candidateId}")
    public R<Map<String, Object>> update(@PathVariable Long targetUserId,
                                         @PathVariable Long candidateId,
                                         @RequestParam("email") String ownerEmail,
                                         @RequestBody Map<String, Object> fields)
    {
        checkAccess(targetUserId);
        Candidate candidate = repository.findById(candidateId)
                .orElseThrow(() -> new ServiceException("简历不存在"));
        if (!owns(candidate, targetUserId, ownerEmail))
            throw new ServiceException("目标简历不属于指定用户");
        Map<String, Object> before = safeView(candidate);
        applyAllowedFields(candidate, fields);
        if (candidate.getOwnerUserId() == null) candidate.setOwnerUserId(targetUserId);
        Candidate saved = repository.save(candidate);
        Map<String, Object> after = safeView(saved);
        // 事务已提交（repository.save 边界），发布"简历被他人修改"站内通知（监听器统一过滤本人操作）
        eventPublisher.publishEvent(UserModifiedEvent.of(SecurityUtils.getUserId(), targetUserId,
                UserModifiedEvent.DOMAIN_RESUME, candidateId, "修改了你的简历档案（AI 助手代操作）",
                buildResumeChanges(before, after)));
        return R.ok(Map.of("before", before, "after", after));
    }

    private void applyAllowedFields(Candidate candidate, Map<String, Object> fields)
    {
        if (fields == null || fields.isEmpty()) throw new ServiceException("没有可修改字段");
        if (fields.containsKey("name"))
        {
            String value = text(fields.get("name"));
            if (value.isEmpty() || value.length() > 64) throw new ServiceException("姓名格式不正确");
            candidate.setName(value);
        }
        if (fields.containsKey("phone"))
        {
            String value = text(fields.get("phone"));
            if (!PHONE.matcher(value).matches()) throw new ServiceException("手机号格式不正确");
            candidate.setPhone(value);
        }
        if (fields.containsKey("email"))
        {
            String value = text(fields.get("email"));
            if (!EMAIL.matcher(value).matches() || value.length() > 128) throw new ServiceException("邮箱格式不正确");
            candidate.setEmail(value);
        }
        if (fields.containsKey("workExperience")) candidate.setWorkExperience(limited(fields.get("workExperience"), 20000, "工作经历"));
        if (fields.containsKey("projectExperience")) candidate.setProjectExperience(limited(fields.get("projectExperience"), 20000, "项目经验"));
        if (fields.containsKey("techStack")) candidate.setTechStack(limited(fields.get("techStack"), 2048, "技能信息"));
        if (fields.containsKey("targetPosition")) candidate.setTargetPosition(limited(fields.get("targetPosition"), 128, "目标岗位"));
    }

    private boolean owns(Candidate candidate, Long targetUserId, String email)
    {
        return Objects.equals(candidate.getOwnerUserId(), targetUserId)
                || (email != null && !email.isBlank() && email.equalsIgnoreCase(candidate.getEmail()));
    }

    /** 简历可编辑字段级 diff（safeView 的 key 即字段名，长文本由 diff 截断） */
    private List<UserModifiedEvent.ChangeItem> buildResumeChanges(Map<String, Object> before, Map<String, Object> after)
    {
        List<UserModifiedEvent.ChangeItem> changes = new ArrayList<>();
        for (String key : List.of("name", "phone", "email", "targetPosition", "techStack", "workExperience", "projectExperience"))
        {
            UserModifiedEvent.ChangeItem item = UserModifiedEvent.diff(RESUME_FIELD_LABELS.get(key),
                    before.get(key), after.get(key));
            if (item != null)
            {
                changes.add(item);
            }
        }
        return changes;
    }

    private static final Map<String, String> RESUME_FIELD_LABELS = Map.of(
            "name", "姓名",
            "phone", "手机号",
            "email", "邮箱",
            "targetPosition", "目标岗位",
            "techStack", "技能信息",
            "workExperience", "工作经历",
            "projectExperience", "项目经历");

    private void checkAccess(Long targetUserId)
    {
        Long actor = SecurityUtils.getUserId();
        if (!Objects.equals(actor, targetUserId) && !SecurityUtils.isAdmin(actor))
            throw new ServiceException("无权访问或修改其他用户的简历");
    }

    private Map<String, Object> safeView(Candidate c)
    {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("candidateId", c.getId());
        map.put("name", c.getName());
        map.put("phone", c.getPhone());
        map.put("email", c.getEmail());
        map.put("targetPosition", c.getTargetPosition());
        map.put("school", c.getSchool());
        map.put("education", c.getEducation());
        map.put("workYears", c.getWorkYears());
        map.put("techStack", c.getTechStack());
        map.put("workExperience", c.getWorkExperience());
        map.put("projectExperience", c.getProjectExperience());
        map.put("updatedAt", c.getUpdatedAt());
        return map;
    }

    private String text(Object value) { return value == null ? "" : String.valueOf(value).trim(); }

    private String limited(Object value, int max, String label)
    {
        String text = text(value);
        if (text.length() > max) throw new ServiceException(label + "不能超过" + max + "字符");
        return text;
    }
}
