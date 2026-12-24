package com.lxq.cloud.module.resume.repository;

import com.lxq.cloud.module.resume.entity.RuleConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface RuleConfigRepository extends JpaRepository<RuleConfig, Long> {

    Optional<RuleConfig> findByRuleKey(String ruleKey);
}
