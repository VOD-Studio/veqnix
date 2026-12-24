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
 * 游戏模块数据源 → monomer-lxq-cloud（2026-09-14 新增 game 组；首期五子棋，game_type/game_room/game_move/game_invite 四表）。
 *
 * <p>与 forum/im 组同库同装配形态：分组仅为事务隔离与独立 mapper 扫描。
 * 玩家昵称/头像 JOIN sys_user（同库），不建外键。分页插件复用 PlatformDbConfig.paginationInterceptor()。
 *
 * @author lxq
 */
@Configuration
@MapperScan(basePackages = "com.lxq.cloud.module.game.mapper",
        nameGenerator = org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator.class, sqlSessionTemplateRef = "gameSqlSessionTemplate")
public class GameDbConfig
{
    @Bean("gameSqlSessionFactory")
    public SqlSessionFactory gameSqlSessionFactory(@Qualifier("gameDataSource") DataSource dataSource) throws Exception
    {
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setTypeAliasesPackage("com.lxq.cloud.module.game");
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

    @Bean("gameSqlSessionTemplate")
    public SqlSessionTemplate gameSqlSessionTemplate(@Qualifier("gameSqlSessionFactory") SqlSessionFactory factory)
    {
        return new SqlSessionTemplate(factory);
    }

}
