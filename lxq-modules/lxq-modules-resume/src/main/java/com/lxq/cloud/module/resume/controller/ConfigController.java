package com.lxq.cloud.module.resume.controller;

import com.lxq.cloud.module.resume.entity.RuleConfig;
import com.lxq.cloud.module.resume.repository.RuleConfigRepository;
import com.lxq.common.security.annotation.Logical;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresRoles;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 规则/阈值动态配置接口（原 /api/config/** 由自研拦截器保护，现改为平台统一登录鉴权）
 */
@RestController
@RequestMapping("/api/config/rules")
@RequiredArgsConstructor
public class ConfigController {

    private final RuleConfigRepository ruleConfigRepository;

    /** 全部规则 */
    @RequiresLogin
    @GetMapping
    public List<RuleConfig> list() {
        return ruleConfigRepository.findAll();
    }

    /** 修改规则（阈值/权重/等级映射等） */
    @RequiresLogin
    @RequiresRoles(value = {"hr", "admin"}, logical = Logical.OR)
    @PutMapping("/{ruleKey}")
    public RuleConfig update(@PathVariable("ruleKey") String ruleKey, @RequestBody RuleConfig patch) {
        RuleConfig config = ruleConfigRepository.findByRuleKey(ruleKey)
                .orElseThrow(() -> new IllegalArgumentException("规则不存在: " + ruleKey));
        if (patch.getRuleValue() != null) {
            config.setRuleValue(patch.getRuleValue());
        }
        if (patch.getEnabled() != null) {
            config.setEnabled(patch.getEnabled());
        }
        if (patch.getDescription() != null) {
            config.setDescription(patch.getDescription());
        }
        return ruleConfigRepository.save(config);
    }
}
