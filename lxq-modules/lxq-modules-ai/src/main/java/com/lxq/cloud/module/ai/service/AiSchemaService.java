package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.toolkit.CollectionUtils;
import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.config.AiDataSourceConfig;
import com.lxq.common.redis.service.RedisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 多业务库 Schema 摘要服务：
 * 遍历 ai.datasources 注册的每个库，读 information_schema 生成「库 -> 表(注释) -> 列(注释)」摘要，
 * 注入系统提示词供 NL2SQL 选表；结果缓存 Redis 30 分钟。
 *
 * @author lxq
 */
@Service
public class AiSchemaService
{
    private static final Logger log = LoggerFactory.getLogger(AiSchemaService.class);

    // v2：2026-09-09 新增 forum/im 只读库，升版本号让旧 schema 摘要立即失效
    private static final String CACHE_KEY = "ai:schema:summary:v2";
    private static final long CACHE_MINUTES = 30;

    /** 单库最多摘要的表数（防大库撑爆提示词） */
    private static final int MAX_TABLES_PER_DB = 60;

    private final AiProperties properties;
    private final Map<String, ?> dataSources;
    private final RedisService redisService;

    public AiSchemaService(AiProperties properties,
                           @Qualifier("aiBusinessDataSources") Map<String, ?> dataSources,
                           RedisService redisService)
    {
        this.properties = properties;
        this.dataSources = dataSources;
        this.redisService = redisService;
    }

    /**
     * 获取全部业务库的表结构摘要文本（带缓存）
     */
    public String getSchemaSummary()
    {
        String cached = redisService.getCacheObject(CACHE_KEY);
        if (cached != null)
        {
            return cached;
        }
        StringBuilder sb = new StringBuilder("## 可查询的业务数据库与表结构\n");
        properties.getDatasources().forEach((name, ds) -> {
            if (!dataSources.containsKey(name))
            {
                return;
            }
            sb.append("### 库 ").append(name).append("（").append(ds.getLabel()).append("）\n");
            String summary = buildDbSummary(name, ds.getUrl());
            sb.append(summary == null ? "（schema 读取失败）\n" : summary).append('\n');
        });
        String result = sb.toString();
        redisService.setCacheObject(CACHE_KEY, result, Long.valueOf(CACHE_MINUTES), TimeUnit.MINUTES);
        return result;
    }

    /** 从 JDBC URL 提取库名 */
    private String extractDbName(String url)
    {
        int slash = url.lastIndexOf('/');
        String tail = slash >= 0 ? url.substring(slash + 1) : url;
        int q = tail.indexOf('?');
        return q >= 0 ? tail.substring(0, q) : tail;
    }

    /** 读取单库表/列注释摘要 */
    @SuppressWarnings("unchecked")
    private String buildDbSummary(String dsName, String url)
    {
        String dbName = extractDbName(url);
        javax.sql.DataSource ds = (javax.sql.DataSource) dataSources.get(dsName);
        Map<String, List<String>> tableColumns = new LinkedHashMap<>();
        String sql = "SELECT TABLE_NAME, COLUMN_NAME, COLUMN_COMMENT, COLUMN_TYPE FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = ? ORDER BY TABLE_NAME, ORDINAL_POSITION";
        try (Connection conn = ds.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql))
        {
            ps.setString(1, dbName);
            try (ResultSet rs = ps.executeQuery())
            {
                while (rs.next())
                {
                    String table = rs.getString(1);
                    if (isExcluded(table))
                    {
                        continue;
                    }
                    List<String> cols = tableColumns.computeIfAbsent(table, k -> new ArrayList<>());
                    if (cols.size() < 20)
                    {
                        String columnName = rs.getString(2);
                        if (isSensitiveColumn(columnName))
                        {
                            continue;
                        }
                        String comment = rs.getString(3);
                        String type = rs.getString(4);
                        cols.add(columnName + (comment != null && !comment.isEmpty() ? "(" + comment + ")" : "") + " " + type);
                    }
                }
            }
        }
        catch (Exception e)
        {
            log.error("[AI-Schema] 读库失败 {}: {}", dsName, e.getMessage());
            return null;
        }
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (Map.Entry<String, List<String>> e : tableColumns.entrySet())
        {
            if (count++ >= MAX_TABLES_PER_DB)
            {
                sb.append("...（其余 ").append(tableColumns.size() - MAX_TABLES_PER_DB).append(" 张表略）\n");
                break;
            }
            sb.append("- ").append(e.getKey()).append(": ").append(String.join(", ", e.getValue())).append('\n');
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private boolean isExcluded(String table)
    {
        if (properties.getSql() == null || properties.getSql().getSensitiveColumns() == null)
        {
            return false;
        }
        String lower = table.toLowerCase();
        for (String key : properties.getSql().getExcludeTables())
        {
            if (lower.contains(key.toLowerCase()))
            {
                return true;
            }
        }
        return false;
    }

    private boolean isSensitiveColumn(String column)
    {
        if (properties.getSql() == null || properties.getSql().getSensitiveColumns() == null) return false;
        String lower = column.toLowerCase();
        for (String key : properties.getSql().getSensitiveColumns())
        {
            if (lower.contains(key.toLowerCase())) return true;
        }
        return false;
    }
}
