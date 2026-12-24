package com.lxq.cloud.module.ai.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.Map;

/**
 * 门户公共信息查询（公告 / 在招岗位）。
 *
 * <p>SQL 固定写死、走 NL2SQL 只读连接池（aiBusinessDataSources），不给模型生成 SQL 的机会；
 * 与 DatabaseQueryTool 相同的安全风格：只读连接、行数上限、结果截断。</p>
 *
 * @author lxq
 */
@Service
public class PortalPublicInfoService
{
    private static final Logger log = LoggerFactory.getLogger(PortalPublicInfoService.class);

    private static final int CELL_MAX = 200;
    private static final int RESULT_MAX = 3000;

    private static final String NOTICE_SQL =
            "SELECT notice_id, notice_title, notice_type, create_time FROM sys_notice "
                    + "WHERE status = '0' ORDER BY create_time DESC LIMIT 10";

    private static final String JOB_POSITION_SQL =
            "SELECT id, name, category, required_skills, min_work_years, salary_range, headcount "
                    + "FROM job_position WHERE enabled = 1 ORDER BY id LIMIT 50";

    private final Map<String, ? extends DataSource> dataSources;

    public PortalPublicInfoService(@Qualifier("aiBusinessDataSources") Map<String, ? extends DataSource> dataSources)
    {
        this.dataSources = dataSources;
    }

    /** 最新 10 条正常状态公告 */
    public String notices()
    {
        return query("platform", NOTICE_SQL);
    }

    /** 在招岗位（启用中，≤50 条） */
    public String jobPositions()
    {
        return query("resume", JOB_POSITION_SQL);
    }

    private String query(String dsName, String sql)
    {
        DataSource ds = dataSources.get(dsName);
        if (ds == null)
        {
            return "公共信息数据源未配置（" + dsName + "）";
        }
        StringBuilder result = new StringBuilder();
        int rowCount = 0;
        try (Connection conn = ds.getConnection())
        {
            conn.setReadOnly(true);
            try (PreparedStatement ps = conn.prepareStatement(sql))
            {
                ps.setQueryTimeout(15);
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
                            String value = rs.getString(i);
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
            log.error("[AI-PublicInfo] 查询失败 {}: {}", dsName, e.getMessage());
            return "公共信息查询失败：" + e.getMessage();
        }
        return result.length() > RESULT_MAX
                ? result.substring(0, RESULT_MAX) + "\n...（结果过长截断）" : result.toString();
    }
}
