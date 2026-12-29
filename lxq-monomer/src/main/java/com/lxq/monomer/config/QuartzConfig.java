package com.lxq.monomer.config;

import java.util.Properties;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.quartz.SchedulerFactoryBean;

/**
 * Quartz 调度器（QuartzAutoConfiguration 已在启动类排除）。
 *
 * <p>显式装配而非自动装配，沿用原 job 服务的 RAMJobStore 行为：
 * @PostConstruct scheduler.clear() 后从 monomer-lxq-cloud.sys_job 重注册任务。
 *
 * <p>SchedulerFactoryBean 即 Scheduler 的 FactoryBean：bean 名 platformScheduler
 * 对外暴露的类型就是 Scheduler。
 *
 * @author lxq
 */
@Configuration
public class QuartzConfig
{
    /** job 模块用（任务定义来自 monomer-lxq-cloud.sys_job）；@Primary 供 actuator QuartzEndpoint 解析 */
    @Bean
    @org.springframework.context.annotation.Primary
    public SchedulerFactoryBean platformScheduler(
            @org.springframework.beans.factory.annotation.Value("${lxq.deploy.managed:false}") boolean managed)
    {
        SchedulerFactoryBean factory = new SchedulerFactoryBean();
        factory.setSchedulerName("platformScheduler");
        // 与原服务自动装配行为一致：内存 JobStore（qrtz_* 表为遗留物，运行时不用）
        Properties props = new Properties();
        props.setProperty("org.quartz.jobStore.class", "org.quartz.simpl.RAMJobStore");
        props.setProperty("org.quartz.threadPool.class", "org.quartz.simpl.SimpleThreadPool");
        props.setProperty("org.quartz.threadPool.threadCount", "10");
        props.setProperty("org.quartz.threadPool.threadPriority", "5");
        props.setProperty("org.quartz.scheduler.instanceID", "AUTO");
        factory.setQuartzProperties(props);
        factory.setOverwriteExistingJobs(true);
        factory.setAutoStartup(!managed);
        factory.setStartupDelay(15);
        return factory;
    }
}
