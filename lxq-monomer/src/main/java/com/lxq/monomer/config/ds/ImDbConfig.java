package com.lxq.monomer.config.ds;

import javax.sql.DataSource;

import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;

/**
 * 即时聊天数据源 → monomer-lxq-cloud（2026-09-10 库合并；历史独立库 monomer-lxq-chat 已 DROP，原 utf8mb4_bin 表排序规则随表保留）。
 *
 * @author lxq
 */
@Configuration
@MapperScan(basePackages = { "com.lxq.cloud.module.im.mapper", "com.lxq.cloud.module.im.notify.mapper",
        "com.lxq.cloud.module.im.group.mapper", "com.lxq.cloud.module.im.collab.mapper",
        "com.lxq.cloud.module.im.bot.mapper" },
        nameGenerator = org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator.class, sqlSessionTemplateRef = "imSqlSessionTemplate")
public class ImDbConfig
{
    @Bean("imSqlSessionFactory")
    public SqlSessionFactory imSqlSessionFactory(@Qualifier("imDataSource") DataSource dataSource) throws Exception
    {
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setTypeAliasesPackage("com.lxq.cloud.module.im");
        factory.setPlugins(PlatformDbConfig.paginationInterceptor());
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setLogImpl(org.apache.ibatis.logging.slf4j.Slf4jImpl.class);
        factory.setConfiguration(configuration);
        // 多数据源下每组 MP 工厂各打一次 ASCII banner：仅保留 im 组这一条作启动标识，
        // 其余 MP 组（game/forum/email/ai）均已 setBanner(false)
        GlobalConfig globalConfig = new GlobalConfig();
        globalConfig.setBanner(true);
        factory.setGlobalConfig(globalConfig);
        return factory.getObject();
    }

    @Bean("imSqlSessionTemplate")
    public SqlSessionTemplate imSqlSessionTemplate(@Qualifier("imSqlSessionFactory") SqlSessionFactory factory)
    {
        return new SqlSessionTemplate(factory);
    }

}
