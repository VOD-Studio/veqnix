package com.lxq.monomer.config.ds;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.orm.jpa.EntityManagerFactoryInfo;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.core.env.MapPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Mockito.when;

/**
 * 单数据源收敛回归：旧 bean 名全部是同一个池/同一个事务管理器的别名，各模块的 @Qualifier 与 @Transactional(value=…) 不用改。
 */
class MonomerDataSourceConfigTest
{
    private static final String[] DATA_SOURCE_NAMES = { "dataSource", "platformDataSource", "emailDataSource",
            "aiDataSource", "imDataSource", "resumeDataSource", "forumDataSource", "gameDataSource", "musicDataSource" };

    private static final String[] TX_NAMES = { "transactionManager", "emailTransactionManager", "aiTransactionManager",
            "imTransactionManager", "forumTransactionManager", "gameTransactionManager", "musicTransactionManager" };

    /** 模拟各模块按旧名 @Qualifier 注入（im 数据源、music 事务管理器） */
    @Configuration
    static class LegacyConsumer
    {
        @Autowired
        @Qualifier("imDataSource")
        DataSource imDataSource;

        @Autowired
        @Qualifier("resumeDataSource")
        DataSource resumeDataSource;

        @Autowired
        @Qualifier("musicTransactionManager")
        PlatformTransactionManager musicTx;
    }

    @Configuration
    @EnableConfigurationProperties
    @Import({ MonomerDataSourceConfig.class, LegacyConsumer.class })
    static class Boot
    {
        @Bean
        static org.springframework.boot.context.properties.ConfigurationPropertiesBindingPostProcessor binder()
        {
            return new org.springframework.boot.context.properties.ConfigurationPropertiesBindingPostProcessor();
        }
    }

    private static AnnotationConfigApplicationContext context()
    {
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        // Hikari 懒建池，上下文启动不需要真实数据库
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                "monomer.datasource.jdbc-url", "jdbc:mysql://127.0.0.1:1/none",
                "monomer.datasource.username", "u",
                "monomer.datasource.password", "p",
                "monomer.datasource.maximum-pool-size", "7")));
        ctx.register(Boot.class);
        ctx.refresh();
        return ctx;
    }

    @Test
    void allLegacyNamesAreAliasesOfOnePool()
    {
        try (AnnotationConfigApplicationContext ctx = context())
        {
            DataSource first = ctx.getBean(DATA_SOURCE_NAMES[0], DataSource.class);
            for (String name : DATA_SOURCE_NAMES)
            {
                assertSame(first, ctx.getBean(name, DataSource.class), name);
            }
            HikariDataSource hikari = (HikariDataSource) first;
            assertEquals(7, hikari.getMaximumPoolSize(), "monomer.datasource.* 属性应绑定到池");
            assertEquals("monomer", hikari.getPoolName());
            assertEquals(1, ctx.getBeansOfType(DataSource.class).size(), "不应再有第二个 DataSource bean");
        }
    }

    @Test
    void allLegacyTransactionManagerNamesAreOneBean()
    {
        try (AnnotationConfigApplicationContext ctx = context())
        {
            DataSourceTransactionManager first = ctx.getBean(TX_NAMES[0], DataSourceTransactionManager.class);
            for (String name : TX_NAMES)
            {
                assertSame(first, ctx.getBean(name, PlatformTransactionManager.class), name);
            }
            assertSame(ctx.getBean("dataSource"), first.getDataSource());
            assertSame(first, ctx.getBean(PlatformTransactionManager.class), "裸 @Transactional 走默认（@Primary）");
        }
    }

    @Test
    void qualifierInjectionByLegacyNameStillWorks()
    {
        try (AnnotationConfigApplicationContext ctx = context())
        {
            LegacyConsumer consumer = ctx.getBean(LegacyConsumer.class);
            assertSame(ctx.getBean("dataSource"), consumer.imDataSource);
            assertSame(ctx.getBean("dataSource"), consumer.resumeDataSource);
            assertSame(ctx.getBean("transactionManager"), consumer.musicTx);
        }
    }

    @Test
    void resumeJpaTransactionManagerDoesNotManageTheSharedDataSource()
    {
        DataSource shared = mock(DataSource.class);
        EntityManagerFactory emf = mock(EntityManagerFactory.class, withSettings().extraInterfaces(EntityManagerFactoryInfo.class));
        when(((EntityManagerFactoryInfo) emf).getDataSource()).thenReturn(shared);

        // 对照：默认的 JpaTransactionManager 会从 EMF 取出 DataSource 一并管理——与 JDBC 事务管理器共用池时，
        // 在 JDBC 事务内调用简历 @Transactional 会触发 "Pre-bound JDBC Connection found!"
        assertNotNull(new JpaTransactionManager(emf).getDataSource());

        JpaTransactionManager ours = new ResumeJpaConfig().resumeTransactionManager(emf);
        ours.afterPropertiesSet();
        assertNull(ours.getDataSource(), "简历 JPA 事务管理器不得接管共享 DataSource（Spring 容器初始化会再调一次 afterPropertiesSet）");
    }
}
