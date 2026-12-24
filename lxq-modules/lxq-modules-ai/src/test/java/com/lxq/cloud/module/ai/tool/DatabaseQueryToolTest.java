package com.lxq.cloud.module.ai.tool;

import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.mapper.AiSqlLogMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * NL2SQL 安全边界：别名不能绕过敏感列脱敏、普通用户禁用、非 SELECT 拒绝。
 */
class DatabaseQueryToolTest
{
    private static ToolContext context(boolean admin)
    {
        return new ToolContext(Map.of("userId", 1L, "isAdmin", admin));
    }

    private static DatabaseQueryTool tool(DataSource dataSource)
    {
        AiProperties properties = new AiProperties();
        return new DatabaseQueryTool(properties, Map.of("platform", dataSource), mock(AiSqlLogMapper.class));
    }

    /** 模拟一列结果：标签为别名、原始列名为 phonenumber */
    private static DataSource aliasedPhoneResult() throws Exception
    {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        ResultSetMetaData meta = mock(ResultSetMetaData.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.getMetaData()).thenReturn(meta);
        when(meta.getColumnCount()).thenReturn(1);
        when(meta.getColumnLabel(1)).thenReturn("p");
        when(meta.getColumnName(1)).thenReturn("phonenumber");
        when(resultSet.next()).thenReturn(true, false);
        when(resultSet.getString(1)).thenReturn("13812345678");
        return dataSource;
    }

    @Test
    void aliasDoesNotBypassSensitiveColumnMasking() throws Exception
    {
        String result = tool(aliasedPhoneResult())
                .queryDatabase("platform", "SELECT phonenumber AS p FROM sys_user", context(true));

        assertFalse(result.contains("13812345678"), result);
        assertTrue(result.contains("***"), result);
    }

    @Test
    void nonAdminIsDenied() throws Exception
    {
        DataSource dataSource = mock(DataSource.class);
        String result = tool(dataSource).queryDatabase("platform", "SELECT user_id FROM sys_user", context(false));

        assertTrue(result.contains("权限不足"), result);
        verify(dataSource, never()).getConnection();
    }

    @Test
    void writeStatementsAndCredentialColumnsAreRejected() throws Exception
    {
        DataSource dataSource = mock(DataSource.class);
        DatabaseQueryTool tool = tool(dataSource);

        assertTrue(tool.queryDatabase("platform", "UPDATE sys_user SET nick_name='x'", context(true)).contains("不合法"));
        assertTrue(tool.queryDatabase("platform", "SELECT password AS p FROM sys_user", context(true)).contains("不合法"));
        assertTrue(tool.queryDatabase("platform", "SELECT user_id FROM mysql.user", context(true)).contains("不合法"));
        verify(dataSource, never()).getConnection();
    }
}
