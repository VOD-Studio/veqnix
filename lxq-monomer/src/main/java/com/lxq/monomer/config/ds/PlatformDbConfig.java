package com.lxq.monomer.config.ds;

import java.util.Properties;

import javax.sql.DataSource;

import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.github.pagehelper.PageInterceptor;

/**
 * 平台组 MyBatis 装配（system / gen / job 三模块共用）。数据源与事务管理器已收敛为单个（见 MonomerDataSourceConfig），这里只保留本组的 SqlSessionFactory/模板与 mapper 扫描。
 *
 * <p>原微服务形态：system 用 Druid+dynamic-ds（spring.datasource.dynamic.*），
 * gen/job 用单 spring.datasource。单体统一为 Hikari 单池。
 * 持久化栈：原生 MyBatis + PageHelper（PageInterceptor 仅挂本工厂；
 * PageHelperAutoConfiguration 已在启动类排除，避免拦截器被挂到全部模块的工厂）。
 *
 * <p>事务管理器 bean 名保持 "transactionManager"（@Primary，在 MonomerDataSourceConfig）——
 * system/gen/job 内的裸 @Transactional 继续走默认；其余模块旧名是它的别名。
 *
 * @author lxq
 */
@Configuration
@MapperScan(basePackages = { "com.lxq.system.mapper", "com.lxq.gen.mapper", "com.lxq.job.mapper" },
        nameGenerator = org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator.class, sqlSessionTemplateRef = "platformSqlSessionTemplate")
public class PlatformDbConfig
{
    @Bean("platformSqlSessionFactory")
    @Primary
    public SqlSessionFactory platformSqlSessionFactory(@Qualifier("platformDataSource") DataSource dataSource) throws Exception
    {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        // com.lxq.system 递归含 api.domain（SysUser/SysDept 等）与 domain（SysConfig 等），与原 system 服务配置一致
        factory.setTypeAliasesPackage("com.lxq.system,com.lxq.gen.domain,com.lxq.job.domain");
        factory.setMapperLocations(mapperLocations("classpath*:mapper/sys/**/*.xml",
                "classpath*:mapper/generator/**/*.xml", "classpath*:mapper/job/**/*.xml"));
        // PageHelper 分页拦截器（属性对齐 pagehelper-spring-boot-starter 默认行为）
        Properties props = new Properties();
        props.setProperty("helperDialect", "mysql");
        PageInterceptor pageInterceptor = new PageInterceptor();
        pageInterceptor.setProperties(props);
        factory.setPlugins(new Interceptor[] { pageInterceptor });
        return factory.getObject();
    }

    @Bean("platformSqlSessionTemplate")
    @Primary
    public SqlSessionTemplate platformSqlSessionTemplate(@Qualifier("platformSqlSessionFactory") SqlSessionFactory factory)
    {
        return new SqlSessionTemplate(factory);
    }

    static Resource[] mapperLocations(String... patterns) throws Exception
    {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        java.util.List<Resource> resources = new java.util.ArrayList<>();
        for (String pattern : patterns)
        {
            Resource[] found = resolver.getResources(pattern);
            if (found.length == 0)
            {
                throw new IllegalStateException("mapperLocations 未命中任何文件: " + pattern);
            }
            resources.addAll(java.util.Arrays.asList(found));
        }
        return resources.toArray(new Resource[0]);
    }

    /** 各 MP 组共用的分页拦截器构建（email/ai/im 各自 new，避免 bean 同名） */
    static MybatisPlusInterceptor paginationInterceptor()
    {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }
}
