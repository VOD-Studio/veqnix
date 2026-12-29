package com.lxq.cloud.module.ai.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.lxq.cloud.module.ai.mapper.AiUsageMapper;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="AI_USAGE_TEST_JDBC", matches="jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/usage104.*")
class AiUsageMysqlTest
{
    @Test
    void dailyUpsertsAndThresholds()
    {
        var ds = new UnpooledDataSource("com.mysql.cj.jdbc.Driver", System.getenv("AI_USAGE_TEST_JDBC"), "root", "");
        var config = new MybatisConfiguration();
        config.setEnvironment(new Environment("test", new JdbcTransactionFactory(), ds));
        config.addMapper(AiUsageMapper.class);
        try (var session = new MybatisSqlSessionFactoryBuilder().build(config).openSession(false))
        {
            var mapper = session.getMapper(AiUsageMapper.class);
            assertNotNull(mapper.since());
            var row = new AiUsageMapper.Entry(LocalDate.of(2026,12,29), "OpenAI", "test", 1, 30, 50, 10, 80, new BigDecimal("0.00031"));
            mapper.add(row);
            mapper.add(row);
            var actual = mapper.daily().stream().filter(e -> "test".equals(e.model())).findFirst().orElseThrow();
            assertEquals(160, actual.tokens());
            assertEquals(2, actual.calls());
            assertEquals(0, actual.cost().compareTo(new BigDecimal("0.00062")));
            mapper.save(new AiUsageMapper.Limits(BigDecimal.ZERO, BigDecimal.TEN, BigDecimal.ONE));
            assertEquals(1, mapper.limits().budgetUsd().intValue());
            assertEquals(1, mapper.claimAlert());
            assertEquals(0, mapper.claimAlert());
            session.rollback();
        }
    }
}
