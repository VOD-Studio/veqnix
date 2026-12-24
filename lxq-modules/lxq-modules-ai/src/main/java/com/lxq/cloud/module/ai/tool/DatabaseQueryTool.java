package com.lxq.cloud.module.ai.tool;

import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.entity.AiSqlLog;
import com.lxq.cloud.module.ai.mapper.AiSqlLogMapper;
import com.lxq.common.security.utils.SecurityUtils;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.util.TablesNamesFinder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * NL2SQL 数据库查询工具（大模型 Function Calling 调用）。
 * 安全约束：
 * 1. JSqlParser 解析校验，仅允许单条 SELECT；
 * 2. 黑名单（INTO OUTFILE/DUMPFILE、FOR UPDATE 等）；
 * 3. 无 LIMIT 强制追加 maxRows 上限；
 * 4. 敏感列脱敏（password/phone/id_card 等 → ***）；
 * 5. 单元格截断 200 字符，结果注入上下文截断 3000 字符；
 * 6. 每次执行写 ai_sql_log 审计。
 *
 * @author lxq
 */
@Component
public class DatabaseQueryTool
{
    private static final Logger log = LoggerFactory.getLogger(DatabaseQueryTool.class);

    private static final Pattern SQL_BLACKLIST = Pattern.compile(
            "into\\s+(outfile|dumpfile)|for\\s+update|lock\\s+in\\s+share\\s+mode|--|/\\*", Pattern.CASE_INSENSITIVE);

    /** 即使管理员也不可通过别名绕过读取凭据/令牌。 */
    private static final Pattern SENSITIVE_SQL = Pattern.compile(
            "\\b(password|passwd|secret|token|api[_-]?key|private[_-]?key|smtp_password_encrypted|auth_config)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SELECT_STAR = Pattern.compile(
            "(?:\\bselect|,)\\s*(?:`?[a-zA-Z_][\\w]*`?\\.)?\\*", Pattern.CASE_INSENSITIVE);
    private static final Pattern DANGEROUS_FUNCTION = Pattern.compile(
            "\\b(load_file|sleep|benchmark|get_lock|release_lock|is_free_lock|is_used_lock|master_pos_wait|sys_exec|sys_eval)\\s*\\(",
            Pattern.CASE_INSENSITIVE);

    private static final int CELL_MAX = 200;
    private static final int RESULT_MAX = 3000;

    private final AiProperties properties;
    private final Map<String, DataSource> dataSources;
    private final AiSqlLogMapper sqlLogMapper;

    @SuppressWarnings("unchecked")
    public DatabaseQueryTool(AiProperties properties,
                             @Qualifier("aiBusinessDataSources") Map<String, ? extends DataSource> dataSources,
                             AiSqlLogMapper sqlLogMapper)
    {
        this.properties = properties;
        this.dataSources = (Map<String, DataSource>) dataSources;
        this.sqlLogMapper = sqlLogMapper;
    }

    @Tool(description = "查询业务数据库（NL2SQL）。db 为库键名（从系统提示词的库列表中选择），sql 为单条 SELECT 语句。返回查询结果文本。")
    public String queryDatabase(
            @ToolParam(description = "目标库键名（库合并后唯一：platform）") String db,
            @ToolParam(description = "单条 SELECT 查询语句") String sql,
            ToolContext toolContext)
    {
        Long userId = contextLong(toolContext, "userId");
        Long sessionId = contextLong(toolContext, "sessionId");
        String userDb = toolContext == null ? null : (String) toolContext.getContext().get("datasource");
        String target = (db == null || db.isBlank()) ? (userDb == null ? primaryDb() : userDb) : db.trim();

        long start = System.currentTimeMillis();
        String finalSql = sql;
        if (!contextBoolean(toolContext, "isAdmin"))
        {
            saveLog(userId, sessionId, target, "[DENIED]", 0, 0, "1", "普通用户禁止使用 NL2SQL");
            return "权限不足：普通用户只能读取服务端提供的本人数据快照，不能执行数据库查询。";
        }
        if (!dataSources.containsKey(target))
        {
            saveLog(userId, sessionId, target, "[DENIED]", 0, 0, "1", "数据源不在配置白名单");
            return "目标数据源不在管理员只读白名单中。";
        }
        if (sql == null || sql.isBlank())
        {
            return "SQL 不能为空。";
        }
        report(toolContext, "模型已规划查询：目标库【" + dbLabel(target) + "】，正在做 SQL 安全校验（" + oneLine(sql, 100) + "）…");
        try
        {
            finalSql = validateAndLimit(sql.trim());
        }
        catch (Exception e)
        {
            saveLog(userId, sessionId, target, sql, 0, 0, "1", "SQL 校验失败: " + e.getMessage());
            report(toolContext, "SQL 校验未通过（" + e.getMessage() + "），已把原因退回模型，等待其修正后重试…");
            return "SQL 不合法（仅允许单条 SELECT）: " + e.getMessage();
        }

        DataSource ds = dataSources.get(target);
        if (ds == null)
        {
            saveLog(userId, sessionId, target, finalSql, 0, 0, "1", "未知的目标库: " + target);
            report(toolContext, "目标库 " + target + " 不存在，已把可选库列表退回模型重新选择…");
            return "未知的目标库: " + target + "，可选: " + String.join(",", dataSources.keySet());
        }
        report(toolContext, "SQL 校验通过（已附加返回行数上限），正在执行查询以获取回答所需数据…");

        StringBuilder result = new StringBuilder();
        int rowCount = 0;
        try (Connection conn = ds.getConnection())
        {
            conn.setReadOnly(true);
            try (PreparedStatement ps = conn.prepareStatement(finalSql))
            {
                ps.setMaxRows(maxRows());
                ps.setQueryTimeout(queryTimeoutSeconds());
                try (ResultSet rs = ps.executeQuery())
                {
                    ResultSetMetaData md = rs.getMetaData();
                    int col = md.getColumnCount();
                    for (int i = 1; i <= col; i++)
                    {
                        result.append(md.getColumnLabel(i)).append(i < col ? "\t" : "");
                    }
                    result.append('\n');
                    while (rs.next() && result.length() < RESULT_MAX)
                    {
                        rowCount++;
                        for (int i = 1; i <= col; i++)
                        {
                            String colName = md.getColumnLabel(i).toLowerCase();
                            // 同时按原始列名判断：只看标签时 SELECT phonenumber AS p 起个别名即可绕过脱敏
                            String sourceName = md.getColumnName(i) == null ? "" : md.getColumnName(i).toLowerCase();
                            String value = rs.getString(i);
                            if (value != null && (isSensitiveColumn(colName) || isSensitiveColumn(sourceName)))
                            {
                                value = "***";
                            }
                            if (value != null && value.length() > CELL_MAX)
                            {
                                value = value.substring(0, CELL_MAX) + "...";
                            }
                            result.append(value).append(i < col ? "\t" : "");
                        }
                        result.append('\n');
                    }
                }
            }
        }
        catch (Exception e)
        {
            long cost = System.currentTimeMillis() - start;
            saveLog(userId, sessionId, target, finalSql, 0, cost, "1", e.getMessage());
            report(toolContext, "查询执行失败（" + e.getMessage() + "），已把原因退回模型，等待其修正后重试…");
            return "查询失败: " + e.getMessage();
        }
        long cost = System.currentTimeMillis() - start;
        String text = result.length() > RESULT_MAX ? result.substring(0, RESULT_MAX) + "\n...（结果过长截断）" : result.toString();
        saveLog(userId, sessionId, target, finalSql, rowCount, cost, "0", preview(text));
        log.info("[AI-NL2SQL] db={} rows={} cost={}ms sql={}", target, rowCount, cost, finalSql.replaceAll("\\s+", " "));
        report(toolContext, "查询完成：返回 " + rowCount + " 行数据、耗时 " + cost + "ms，正在把数据交给模型组织回答…");
        return text;
    }

    /** 通过 ToolContext 注入的进度回调推送思考步骤（编排方未注入时静默跳过） */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void report(ToolContext toolContext, String text)
    {
        if (toolContext == null)
        {
            return;
        }
        Object callback = toolContext.getContext().get("progress");
        if (callback instanceof Consumer)
        {
            try
            {
                ((Consumer) callback).accept(text);
            }
            catch (Exception e)
            {
                log.debug("[AI-NL2SQL] 进度回调失败: {}", e.getMessage());
            }
        }
    }

    /** 库键名 → 展示名（键名） */
    private String dbLabel(String key)
    {
        AiProperties.Datasource ds = properties.getDatasources().get(key);
        return ds == null || ds.getLabel() == null ? key : ds.getLabel() + " " + key;
    }

    /** SQL 压成单行并截断（思考步骤文案展示用） */
    private String oneLine(String sql, int max)
    {
        String s = sql == null ? "" : sql.replaceAll("\\s+", " ").trim();
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    /** 校验仅单条 SELECT，无 LIMIT 时强制追加 */
    private String validateAndLimit(String sql) throws Exception
    {
        if (SQL_BLACKLIST.matcher(sql).find())
        {
            throw new IllegalArgumentException("包含被禁止的子句");
        }
        if (SENSITIVE_SQL.matcher(sql).find())
        {
            throw new IllegalArgumentException("禁止查询凭据、令牌或密钥字段");
        }
        if (SELECT_STAR.matcher(sql).find())
        {
            throw new IllegalArgumentException("禁止 SELECT *，请显式选择非敏感列");
        }
        if (DANGEROUS_FUNCTION.matcher(sql).find())
        {
            throw new IllegalArgumentException("禁止调用文件、锁或延迟执行函数");
        }
        Statement stmt = CCJSqlParserUtil.parse(sql);
        if (!(stmt instanceof Select))
        {
            throw new IllegalArgumentException("仅允许 SELECT 查询");
        }
        Set<String> tables = new TablesNamesFinder().getTables(stmt);
        for (String table : tables)
        {
            String normalized = table == null ? "" : table.replace("`", "").toLowerCase();
            if (normalized.contains("."))
            {
                throw new IllegalArgumentException("禁止跨库或显式 schema 查询");
            }
            if (isExcludedTable(normalized))
            {
                throw new IllegalArgumentException("目标表不在 AI 查询白名单中");
            }
        }
        String trimmed = sql.endsWith(";") ? sql.substring(0, sql.length() - 1) : sql;
        if (!trimmed.toLowerCase().contains("limit"))
        {
            trimmed = trimmed + " LIMIT " + maxRows();
        }
        return trimmed;
    }

    private boolean isExcludedTable(String tableName)
    {
        AiProperties.Sql cfg = properties.getSql();
        if (cfg == null || cfg.getExcludeTables() == null) return false;
        for (String denied : cfg.getExcludeTables())
        {
            if (denied != null && !denied.isBlank()
                    && tableName.startsWith(denied.trim().toLowerCase())) return true;
        }
        return false;
    }

    private int maxRows()
    {
        int configured = properties.getSql() == null ? 100 : properties.getSql().getMaxRows();
        return Math.max(1, Math.min(configured, 500));
    }

    private int queryTimeoutSeconds()
    {
        int configured = properties.getSql() == null ? 15 : properties.getSql().getQueryTimeoutSeconds();
        return Math.max(1, Math.min(configured, 60));
    }

    private boolean isSensitiveColumn(String columnName)
    {
        AiProperties.Sql cfg = properties.getSql();
        if (cfg == null || cfg.getSensitiveColumns() == null)
        {
            return false;
        }
        for (String key : cfg.getSensitiveColumns())
        {
            if (columnName.contains(key.toLowerCase()))
            {
                return true;
            }
        }
        return false;
    }

    private String primaryDb()
    {
        return properties.getDatasources().entrySet().stream()
                .filter(e -> e.getValue().isPrimary())
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(properties.getDatasources().keySet().stream().findFirst().orElse("platform"));
    }

    private Long contextLong(ToolContext ctx, String key)
    {
        if (ctx == null)
        {
            return null;
        }
        Object v = ctx.getContext().get(key);
        return v instanceof Long ? (Long) v : null;
    }

    private boolean contextBoolean(ToolContext ctx, String key)
    {
        if (ctx == null) return false;
        Object value = ctx.getContext().get(key);
        return value instanceof Boolean && (Boolean) value;
    }

    private String preview(String text)
    {
        return text.length() > 500 ? text.substring(0, 500) : text;
    }

    private void saveLog(Long userId, Long sessionId, String db, String sql, int rows, long cost, String status, String error)
    {
        try
        {
            AiSqlLog logEntry = new AiSqlLog();
            logEntry.setUserId(userId != null ? userId : SecurityUtils.getUserId());
            logEntry.setSessionId(sessionId);
            logEntry.setTargetDb(db);
            logEntry.setSqlText(sql);
            logEntry.setRowCount(rows);
            logEntry.setExecTime(cost);
            logEntry.setStatus(status);
            logEntry.setErrorMsg(error != null && error.length() > 500 ? error.substring(0, 500) : error);
            logEntry.setDelFlag("0");
            sqlLogMapper.insert(logEntry);
        }
        catch (Exception e)
        {
            log.warn("[AI-NL2SQL] 审计日志写入失败: {}", e.getMessage());
        }
    }
}
