package com.lxq.cloud.module.resume.config;

import com.lxq.cloud.module.resume.entity.JobPosition;
import com.lxq.cloud.module.resume.repository.JobPositionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 后台数据初始化：内置岗位（不存在时才插入）。
 * 平台统一登录后不再初始化本地管理员账号（原 admin/admin123 seed 已随自研登录体系一起移除）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminDataInitializer implements ApplicationRunner {

    private final JobPositionRepository jobPositionRepository;

    @Override
    public void run(ApplicationArguments args) {
        // 内置岗位
        if (jobPositionRepository.count() == 0) {
            List<JobPosition> seeds = List.of(
                    position("Java高级开发", "IT", "Java,Spring,MySQL,Redis,消息队列", 3, "20K-35K·13薪",
                            "3年以上 Java 后端经验，熟悉 Spring 生态与分布式系统，有高并发项目经验"),
                    position("Java开发", "IT", "Java,Spring,MySQL", 1, "12K-20K·13薪",
                            "1年以上 Java 开发经验，熟悉 Spring Boot、MySQL"),
                    position("前端开发工程师", "IT", "JavaScript,Vue,React", 1, "12K-22K·13薪",
                            "熟悉 Vue/React 主流框架，有工程化与性能优化经验"),
                    position("测试工程师", "IT", "测试,自动化,Python", 1, "10K-18K·13薪",
                            "熟悉功能/自动化测试，掌握接口测试与 CI 集成"),
                    position("数据工程师", "IT", "SQL,Python,Hadoop", 2, "15K-28K·13薪",
                            "熟悉数仓建模、ETL，掌握 SQL 与大数据组件"),
                    position("算法工程师", "IT", "Python,机器学习,深度学习", 3, "25K-45K·14薪",
                            "熟悉机器学习/深度学习框架，有模型落地经验"),
                    position("Go后端开发", "IT", "Go,MySQL,Redis", 2, "18K-30K·13薪",
                            "熟悉 Go 微服务开发，有高并发服务治理经验"),
                    position("Python开发", "IT", "Python,MySQL,Redis", 1, "12K-22K·13薪",
                            "熟悉 Python Web 开发（Django/Flask/FastAPI），了解爬虫或数据处理"),
                    position("运维工程师", "IT", "Linux,Docker,Kubernetes", 2, "12K-22K·13薪",
                            "熟悉 Linux、容器化与 CI/CD，有线上故障处理经验"),
                    position("产品经理", "PRODUCT", "", 2, "15K-25K·13薪",
                            "2年以上互联网产品经验，具备需求分析与原型设计能力"),
                    position("UI设计师", "DESIGN", "", 1, "10K-18K·13薪",
                            "熟练使用 Figma/Sketch，有完整产品设计案例"),
                    position("新媒体运营", "OPERATION", "", 1, "8K-15K·13薪",
                            "熟悉公众号/短视频等平台运营，有内容策划能力"),
                    position("电商运营", "OPERATION", "", 1, "8K-16K·13薪",
                            "熟悉主流电商平台规则，有店铺增长实操经验"),
                    position("市场营销专员", "MARKETING", "", 1, "8K-15K·13薪",
                            "有市场活动策划与渠道推广经验"),
                    position("销售代表", "SALES", "", 0, "6K-12K+提成",
                            "沟通能力强，有客户开发或渠道销售经验优先"),
                    position("HR专员", "HR", "", 1, "7K-12K·13薪",
                            "熟悉招聘/员工关系模块，有互联网行业经验优先")
            );
            jobPositionRepository.saveAll(seeds);
            log.info("初始化内置岗位 {} 个", seeds.size());
        }
    }

    private JobPosition position(String name, String category, String skills, int minYears,
                                 String salary, String requirements) {
        JobPosition p = new JobPosition();
        p.setName(name);
        p.setCategory(category);
        p.setRequiredSkills(skills);
        p.setMinWorkYears(minYears);
        p.setSalaryRange(salary);
        p.setHeadcount(2);
        p.setRequirements(requirements);
        p.setEnabled(true);
        return p;
    }
}
