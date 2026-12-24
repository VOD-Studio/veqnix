package com.lxq.cloud.module.resume.entity;

import jakarta.persistence.*;
import lombok.Data;

/**
 * 规则/阈值配置表（支持动态修改）
 * 内置 key 见 {@link com.lxq.cloud.module.resume.config.RuleDataInitializer}
 */
@Data
@Entity
@Table(name = "rule_config")
public class RuleConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String ruleKey;

    @Column(length = 512)
    private String ruleValue;

    @Column(length = 255)
    private String description;

    private Boolean enabled = true;
}
