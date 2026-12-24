package com.lxq.cloud.module.resume.config;

import com.lxq.cloud.module.resume.entity.RuleConfig;
import com.lxq.cloud.module.resume.repository.RuleConfigRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 内置规则/阈值初始化（仅当 key 不存在时插入，运行期可通过 ConfigController 动态修改）
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RuleDataInitializer implements ApplicationRunner {

    private final RuleConfigRepository ruleConfigRepository;

    /** key -> [默认值, 描述] */
    public static final Map<String, String[]> DEFAULT_RULES = new LinkedHashMap<>();

    static {
        DEFAULT_RULES.put("filter.age.limit", new String[]{"35", "IT 技术岗年龄上限，超过则淘汰"});
        DEFAULT_RULES.put("filter.education.min", new String[]{"本科", "最低学历（博士/硕士/本科/大专/其他）"});
        DEFAULT_RULES.put("filter.fulltime.required", new String[]{"true", "是否要求全日制本科及以上"});
        DEFAULT_RULES.put("filter.workyears.min", new String[]{"3", "最低工作年限"});
        DEFAULT_RULES.put("filter.skill.match.ratio", new String[]{"0.4", "岗位技能匹配度下限（掌握必需技能的比例达到即通过）"});
        // 岗位 → 必需技能映射（意向岗位包含关键词即命中，取最长匹配）
        DEFAULT_RULES.put("skills.java", new String[]{"Java,Spring,MySQL,Redis,消息队列", "Java 岗位必需技能"});
        DEFAULT_RULES.put("skills.python", new String[]{"Python,MySQL,Redis", "Python 岗位必需技能"});
        DEFAULT_RULES.put("skills.前端", new String[]{"JavaScript,Vue,React", "前端岗位必需技能"});
        DEFAULT_RULES.put("skills.go", new String[]{"Go,MySQL,Redis", "Go 岗位必需技能"});
        DEFAULT_RULES.put("skills.测试", new String[]{"测试,自动化", "测试岗位必需技能"});
        DEFAULT_RULES.put("skills.数据", new String[]{"SQL,Python,Hadoop", "数据岗位必需技能"});
        DEFAULT_RULES.put("filter.expert.doubleFirstClass", new String[]{"true", "高级专家岗是否要求双一流院校"});
        DEFAULT_RULES.put("expert.position.keywords", new String[]{"高级专家,架构师", "命中这些关键词的岗位视为高级专家岗"});
        DEFAULT_RULES.put("weight.SKILL", new String[]{"0.30", "评分权重：专业技能深度"});
        DEFAULT_RULES.put("weight.COMMUNICATION", new String[]{"0.15", "评分权重：沟通表达能力"});
        DEFAULT_RULES.put("weight.STABILITY", new String[]{"0.15", "评分权重：职业稳定性"});
        DEFAULT_RULES.put("weight.EDUCATION", new String[]{"0.20", "评分权重：学历背景含金量"});
        DEFAULT_RULES.put("weight.PROJECT", new String[]{"0.20", "评分权重：项目复杂度与影响力"});
        DEFAULT_RULES.put("grade.S", new String[]{"90", "S 级最低分"});
        DEFAULT_RULES.put("grade.A", new String[]{"80", "A 级最低分"});
        DEFAULT_RULES.put("grade.B", new String[]{"70", "B 级最低分"});
        DEFAULT_RULES.put("grade.C", new String[]{"60", "C 级最低分，低于则为 D"});
        DEFAULT_RULES.put("decision.pass.grade", new String[]{"B", "通过所需的最低等级"});
        DEFAULT_RULES.put("decision.weight.screen", new String[]{"0.5", "最终总分中初筛综合评分的权重，其余为笔试分"});
        DEFAULT_RULES.put("flow.node.min.ms", new String[]{"3000", "每个流程节点在看板上的最小停留毫秒数（演示节奏，0=不等待）"});
    }

    @Override
    public void run(ApplicationArguments args) {
        int inserted = 0;
        for (Map.Entry<String, String[]> entry : DEFAULT_RULES.entrySet()) {
            if (ruleConfigRepository.findByRuleKey(entry.getKey()).isEmpty()) {
                RuleConfig config = new RuleConfig();
                config.setRuleKey(entry.getKey());
                config.setRuleValue(entry.getValue()[0]);
                config.setDescription(entry.getValue()[1]);
                config.setEnabled(true);
                ruleConfigRepository.save(config);
                inserted++;
            }
        }
        if (inserted > 0) {
            log.info("初始化规则配置 {} 条", inserted);
        }
    }
}
