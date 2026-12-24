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
 * 邮件模块数据源 → monomer-lxq-cloud（2026-09-10 库合并；历史独立库 monomer-automatic-email-system 已 DROP）。
 * MP 3.5.7（无 mapper XML，Mapper 均继承 BaseMapper）。
 *
 * @author lxq
 */
@Configuration
@MapperScan(basePackages = "com.lxq.cloud.module.email.mapper",
        nameGenerator = org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator.class, sqlSessionTemplateRef = "emailSqlSessionTemplate")
public class EmailDbConfig
{
    @Bean("emailSqlSessionFactory")
    public SqlSessionFactory emailSqlSessionFactory(@Qualifier("emailDataSource") DataSource dataSource) throws Exception
    {
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setTypeAliasesPackage("com.lxq.cloud.module.email");
        factory.setPlugins(PlatformDbConfig.paginationInterceptor());
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setLogImpl(org.apache.ibatis.logging.slf4j.Slf4jImpl.class);
        factory.setConfiguration(configuration);
        // 多数据源下每组 MP 工厂都会打一次 ASCII banner，统一关闭（与 ai 组一致）
        GlobalConfig globalConfig = new GlobalConfig();
        globalConfig.setBanner(false);
        factory.setGlobalConfig(globalConfig);
        return factory.getObject();
    }

    @Bean("emailSqlSessionTemplate")
    public SqlSessionTemplate emailSqlSessionTemplate(@Qualifier("emailSqlSessionFactory") SqlSessionFactory factory)
    {
        return new SqlSessionTemplate(factory);
    }

}
