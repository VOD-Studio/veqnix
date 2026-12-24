package com.lxq.monomer.config.ds;

import java.util.Date;

import javax.sql.DataSource;

import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.lxq.common.security.utils.SecurityUtils;

/**
 * AI 模块主数据源 → monomer-lxq-cloud（2026-09-10 库合并；历史独立库 monomer-lxq-ai 已 DROP）。
 * NL2SQL 只读池由 ai 模块 AiDataSourceConfig 注册（ai.datasources.* 库合并后收敛为单条 platform）。
 * 审计字段填充（aiMetaObjectHandler）自原 ai 模块 MybatisPlusConfig 迁入（该类已删，避免 5 模块同名 bean）。
 *
 * @author lxq
 */
@Configuration
@MapperScan(basePackages = {"com.lxq.cloud.module.ai.mapper", "com.lxq.cloud.module.ai.knowledge.mapper"},
        nameGenerator = org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator.class, sqlSessionTemplateRef = "aiSqlSessionTemplate")
public class AiDbConfig
{
    @Bean("aiSqlSessionFactory")
    public SqlSessionFactory aiSqlSessionFactory(@Qualifier("aiDataSource") DataSource dataSource,
            @Qualifier("aiMetaObjectHandler") MetaObjectHandler metaObjectHandler) throws Exception
    {
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setTypeAliasesPackage("com.lxq.cloud.module.ai");
        factory.setPlugins(PlatformDbConfig.paginationInterceptor());
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setLogImpl(org.apache.ibatis.logging.slf4j.Slf4jImpl.class);
        factory.setConfiguration(configuration);
        GlobalConfig globalConfig = new GlobalConfig();
        globalConfig.setBanner(false);
        globalConfig.setMetaObjectHandler(metaObjectHandler);
        factory.setGlobalConfig(globalConfig);
        return factory.getObject();
    }

    @Bean("aiSqlSessionTemplate")
    public SqlSessionTemplate aiSqlSessionTemplate(@Qualifier("aiSqlSessionFactory") SqlSessionFactory factory)
    {
        return new SqlSessionTemplate(factory);
    }

    /** 审计字段自动填充（create/update 时间与操作人；无登录上下文时回落 "ai"） */
    @Bean("aiMetaObjectHandler")
    public MetaObjectHandler aiMetaObjectHandler()
    {
        return new MetaObjectHandler()
        {
            @Override
            public void insertFill(MetaObject metaObject)
            {
                this.strictInsertFill(metaObject, "createTime", Date.class, new Date());
                this.strictInsertFill(metaObject, "updateTime", Date.class, new Date());
                try
                {
                    this.strictInsertFill(metaObject, "createBy", String.class, SecurityUtils.getUsername());
                }
                catch (Exception ignored)
                {
                    this.strictInsertFill(metaObject, "createBy", String.class, "ai");
                }
            }

            @Override
            public void updateFill(MetaObject metaObject)
            {
                this.strictUpdateFill(metaObject, "updateTime", Date.class, new Date());
                try
                {
                    this.strictUpdateFill(metaObject, "updateBy", String.class, SecurityUtils.getUsername());
                }
                catch (Exception ignored)
                {
                    this.strictUpdateFill(metaObject, "updateBy", String.class, "ai");
                }
            }
        };
    }
}
