package com.lxq.monomer.config.ds;

import java.util.Properties;

import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;


/**
 * 简历筛选（resume）JPA 数据源 → monomer-lxq-cloud（2026-09-10 库合并；原 monomer-saa20_hr 已 DROP，其遗留 sys_user 登录表未迁移——HR 登录走平台鉴权）。
 * 独立 EntityManagerFactory / JpaTransactionManager（HibernateJpaAutoConfiguration 已在启动类排除）。
 * ddl-auto 维持 update（与原微服务行为一致；单库归单体所有）。
 * GraphConfig 的 MysqlSaver 经 @Qualifier("resumeDataSource") 共用本池。
 *
 * @author lxq
 */
@Configuration
@EnableJpaRepositories(basePackages = "com.lxq.cloud.module.resume.repository",
        entityManagerFactoryRef = "resumeEntityManagerFactory", transactionManagerRef = "resumeTransactionManager")
public class ResumeJpaConfig
{
    @Bean("resumeEntityManagerFactory")
    public LocalContainerEntityManagerFactoryBean resumeEntityManagerFactory(
            @Qualifier("resumeDataSource") DataSource dataSource)
    {
        LocalContainerEntityManagerFactoryBean em = new LocalContainerEntityManagerFactoryBean();
        em.setDataSource(dataSource);
        em.setPackagesToScan("com.lxq.cloud.module.resume.entity");
        HibernateJpaVendorAdapter vendorAdapter = new HibernateJpaVendorAdapter();
        em.setJpaVendorAdapter(vendorAdapter);
        Properties props = new Properties();
        props.setProperty("hibernate.hbm2ddl.auto", "update");
        props.setProperty("hibernate.show_sql", "false");
        props.setProperty("hibernate.format_sql", "false");
        // 与 Spring Boot 自动装配行为一致：驼峰→下划线物理命名策略
        // （缺了它实体属性 ruleKey 会映射到 camel 列而非 rule_key 列）
        props.setProperty("hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy");
        em.setJpaProperties(props);
        return em;
    }

    @Bean("resumeTransactionManager")
    public JpaTransactionManager resumeTransactionManager(
            @Qualifier("resumeEntityManagerFactory") EntityManagerFactory entityManagerFactory)
    {
        // 不接管 DataSource：JpaTransactionManager 默认会从 EMF 取出 DataSource 一并管理，而该池现与 MyBatis 各组共用——
        // 平台 JDBC 事务里调用简历 @Transactional(resumeTransactionManager) 时会因"连接已被其他事务管理器绑定"直接抛
        // IllegalTransactionStateException（Pre-bound JDBC Connection found!）。保持与分池时代一致：JPA 事务独立开连接。
        JpaTransactionManager transactionManager = new JpaTransactionManager(entityManagerFactory)
        {
            @Override
            public void afterPropertiesSet()
            {
                super.afterPropertiesSet();
                setDataSource(null);
            }
        };
        return transactionManager;
    }
}
