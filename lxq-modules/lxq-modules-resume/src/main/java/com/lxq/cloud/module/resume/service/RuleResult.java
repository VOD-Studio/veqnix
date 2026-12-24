package com.lxq.cloud.module.resume.service;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 初筛规则评估结果
 */
@Data
@AllArgsConstructor
public class RuleResult {

    /** 是否通过 */
    private boolean passed;

    /** 淘汰原因（通过时为 null） */
    private String reason;

    /** 邮件模板名（reject-age / reject-general） */
    private String mailTemplate;

    public static RuleResult pass() {
        return new RuleResult(true, null, null);
    }

    public static RuleResult reject(String reason, String mailTemplate) {
        return new RuleResult(false, reason, mailTemplate);
    }
}
