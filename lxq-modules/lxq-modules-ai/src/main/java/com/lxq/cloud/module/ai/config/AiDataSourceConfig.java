package com.lxq.cloud.module.ai.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Map;

/**
 * NL2SQL 多业务库数据源注册。
 * AI 自身业务数据走主数据源（lxq-ai 库，MP 自动装配），
 * 这里按 ai.datasources.* 配置为每个业务库建独立只读 Hikari 连接池，
 * DatabaseQueryTool 按模型指定的库路由执行。
 *
 * @author lxq
 */
@Configuration
public class AiDataSourceConfig
{
    private static final Logger log = LoggerFactory.getLogger(AiDataSourceConfig.class);

    @Bean("aiBusinessDataSources")
    public Map<String, HikariDataSource> aiBusinessDataSources(AiProperties properties)
    {
        Map<String, HikariDataSource> map = new HashMap<>();
        properties.getDatasources().forEach((name, ds) -> {
            try
            {
                HikariConfig config = new HikariConfig();
                config.setJdbcUrl(ds.getUrl());
                config.setUsername(ds.getUsername());
                config.setPassword(ds.getPassword());
                config.setPoolName("ai-nl2sql-" + name);
                config.setMaximumPoolSize(4);
                config.setMinimumIdle(1);
                config.setConnectionTimeout(8000);
                config.setReadOnly(true);
                HikariDataSource dataSource = new HikariDataSource(config);
                map.put(name, dataSource);
                log.info("[AI-NL2SQL] 注册业务库数据源: {} -> {} ({})", name, ds.getLabel(), ds.getUrl());
            }
            catch (Exception e)
            {
                log.error("[AI-NL2SQL] 业务库数据源注册失败: {} - {}", name, e.getMessage());
            }
        });
        return map;
    }
}
