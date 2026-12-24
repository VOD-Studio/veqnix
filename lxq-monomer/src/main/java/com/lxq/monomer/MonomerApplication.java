package com.lxq.monomer;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.quartz.QuartzAutoConfiguration;
import org.springframework.boot.autoconfigure.session.SessionAutoConfiguration;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 云门户单体应用唯一启动入口（端口 9299）。
 *
 * <p>架构说明：
 * <ul>
 *   <li>聚合全部业务模块（system/gen/job/file/email/resume/ai/im/forum）与 lxq-auth，
 *       模块间调用经 com.lxq.monomer.local 本地实现（原 Feign 接口契约不变）。</li>
 *   <li>URL 前缀与原网关路由一致（/auth /code /schedule /system /file /email /resume /ai /forum；
 *       im 原生 /api/im/** 与 /ws/chat），由 ModulePathPrefixConfig 按包注入，Controller 零改动。</li>
 *   <li>单数据源（monomer-lxq-cloud，MonomerDataSourceConfig；旧 bean 名为别名）+ 按模块分的 SqlSessionFactory 由 config.ds.* 显式装配；MyBatis/MyBatis-Plus/JPA 的
 *       自动装配全部排除，PageHelper 拦截器仅挂在 platform 工厂。</li>
 *   <li>排除 Quartz 自动装配：job 模块使用独立的 SchedulerFactoryBean（platformScheduler）。</li>
 *   <li>排除 Redis 自动装配：RedisConfig（lxq-common-redis）显式装配 redisTemplate。</li>
 * </ul>
 *
 * @author lxq
 */
@EnableCaching
@EnableAsync
@EnableScheduling
@EnableAspectJAutoProxy(exposeProxy = true)
@SpringBootApplication(scanBasePackages = { "com.lxq" }, exclude = {
        DataSourceAutoConfiguration.class,
        DataSourceTransactionManagerAutoConfiguration.class,
        org.mybatis.spring.boot.autoconfigure.MybatisAutoConfiguration.class,
        com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration.class,
        com.github.pagehelper.autoconfigure.PageHelperAutoConfiguration.class,
        QuartzAutoConfiguration.class,
        HibernateJpaAutoConfiguration.class,
        JpaRepositoriesAutoConfiguration.class,
        SessionAutoConfiguration.class })
public class MonomerApplication
{
    public static void main(String[] args)
    {
        SpringApplication.run(MonomerApplication.class, args);
        System.out.println("(♥◠‿◠)ﾉﾞ  云门户单体应用启动成功   ლ(´ڡ`ლ)ﾞ");
    }
}
