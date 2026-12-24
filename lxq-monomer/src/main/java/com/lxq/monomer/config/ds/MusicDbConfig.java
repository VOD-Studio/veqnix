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
 * 云音乐模块数据源 → monomer-lxq-cloud（2026-10-28 新增 music 组；music_netease_account/music_site_playlist 两表）。
 *
 * <p>与 game/forum 组同库同装配形态：分组仅为事务隔离与独立 mapper 扫描；后台绑定列表 JOIN sys_user（同库）。
 *
 * @author lxq
 */
@Configuration
@MapperScan(basePackages = "com.lxq.cloud.module.music.mapper",
        nameGenerator = org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator.class, sqlSessionTemplateRef = "musicSqlSessionTemplate")
public class MusicDbConfig
{
    @Bean("musicSqlSessionFactory")
    public SqlSessionFactory musicSqlSessionFactory(@Qualifier("musicDataSource") DataSource dataSource) throws Exception
    {
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setTypeAliasesPackage("com.lxq.cloud.module.music");
        factory.setPlugins(PlatformDbConfig.paginationInterceptor());
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setLogImpl(org.apache.ibatis.logging.slf4j.Slf4jImpl.class);
        configuration.setMapUnderscoreToCamelCase(true);
        factory.setConfiguration(configuration);
        GlobalConfig globalConfig = new GlobalConfig();
        globalConfig.setBanner(false);
        factory.setGlobalConfig(globalConfig);
        return factory.getObject();
    }

    @Bean("musicSqlSessionTemplate")
    public SqlSessionTemplate musicSqlSessionTemplate(@Qualifier("musicSqlSessionFactory") SqlSessionFactory factory)
    {
        return new SqlSessionTemplate(factory);
    }

}
