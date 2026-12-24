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
 * 门户论坛数据源 → monomer-lxq-cloud（2026-09-10 库合并；forum_post/forum_comment 两表并入，历史独立库 monomer-forum 已 DROP）。
 *
 * <p>作者昵称/头像与 IM 模块同款：mapper SQL JOIN sys_user（同库），不建外键。
 * 分页插件复用 PlatformDbConfig.paginationInterceptor()。
 *
 * @author lxq
 */
@Configuration
@MapperScan(basePackages = "com.lxq.cloud.module.forum.mapper",
        nameGenerator = org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator.class, sqlSessionTemplateRef = "forumSqlSessionTemplate")
public class ForumDbConfig
{
    @Bean("forumSqlSessionFactory")
    public SqlSessionFactory forumSqlSessionFactory(@Qualifier("forumDataSource") DataSource dataSource) throws Exception
    {
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setTypeAliasesPackage("com.lxq.cloud.module.forum");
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

    @Bean("forumSqlSessionTemplate")
    public SqlSessionTemplate forumSqlSessionTemplate(@Qualifier("forumSqlSessionFactory") SqlSessionFactory factory)
    {
        return new SqlSessionTemplate(factory);
    }

}
