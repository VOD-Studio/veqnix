package com.lxq.cloud.module.im.bot.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.lxq.cloud.module.im.bot.entity.ImGlobalBotGroupMemory;
import com.lxq.cloud.module.im.bot.mapper.ImGlobalBotGroupMemoryMapper;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 只使用隔离库中的连接级临时表，校验真实的可见性 SQL 与并发覆盖保护。 */
@EnabledIfEnvironmentVariable(named = "BOT_MEMORY_TEST_JDBC", matches = "jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/usage104.*")
class ImGlobalBotGroupMemoryMysqlTest
{
    @Test void onlyVisibleSourcesAndUnchangedSnapshotsAreReusable() throws Exception
    {
        var ds = new UnpooledDataSource("com.mysql.cj.jdbc.Driver", System.getenv("BOT_MEMORY_TEST_JDBC"), "root", "");
        var config = new MybatisConfiguration();
        config.setEnvironment(new Environment("test", new JdbcTransactionFactory(), ds));
        config.addMapper(ImGlobalBotGroupMemoryMapper.class);
        try (var session = new MybatisSqlSessionFactoryBuilder().build(config).openSession(false);
             var sql = session.getConnection().createStatement())
        {
            sql.execute("CREATE TEMPORARY TABLE im_group(id BIGINT, status CHAR(1), del_flag CHAR(1))");
            sql.execute("CREATE TEMPORARY TABLE im_federation_room(group_id BIGINT, role VARCHAR(20), kind VARCHAR(20), archived BOOLEAN, federation_room_id VARCHAR(20))");
            sql.execute("CREATE TEMPORARY TABLE im_group_member(group_id BIGINT,user_id BIGINT,role INT,status CHAR(1),muted BOOLEAN,federation_muted_until DATETIME,join_message_id BIGINT)");
            sql.execute("CREATE TEMPORARY TABLE im_group_message(id BIGINT,group_id BIGINT,sender_id BIGINT,del_flag CHAR(1),sender_hidden BOOLEAN,msg_type INT,content TEXT)");
            sql.execute("CREATE TEMPORARY TABLE im_group_message_hidden(message_id BIGINT,user_id BIGINT)");
            sql.execute("CREATE TEMPORARY TABLE im_federation_message(message_id BIGINT,group_id BIGINT,seq BIGINT,federation_id VARCHAR(20),edited BOOLEAN)");
            sql.execute("INSERT INTO im_group VALUES (1,'0','0'),(2,'0','0')");
            sql.execute("INSERT INTO im_federation_room VALUES (1,'owner','group',0,'hub')");
            sql.execute("INSERT INTO im_group_member VALUES (1,3,1,'0',0,NULL,1),(1,4,3,'0',1,NULL,3)");
            sql.execute("INSERT INTO im_group_message VALUES (3,1,3,'0',0,1,''),(4,1,3,'0',0,1,''),(5,1,3,'0',0,1,'no voice'),(6,1,3,'0',0,1,''),(7,1,3,'1',0,1,'')");
            sql.execute("INSERT INTO im_group_message_hidden VALUES (4,4)");
            sql.execute("INSERT INTO im_federation_message VALUES (5,1,20,'visible',0),(6,1,21,'edited',1)");
            var mapper = session.getMapper(ImGlobalBotGroupMemoryMapper.class);
            assertEquals("shared:hub", mapper.audience(1L));
            assertEquals("local", mapper.audience(2L));
            assertEquals(1, mapper.activeRole(1L,3L));
            assertNull(mapper.activeRole(1L,4L));
            var ids = List.of(3L,4L,5L,6L,7L);
            assertEquals(List.of(5L), mapper.visibleSources(1L, ids, true, 3L));
            var source = mapper.declarationSource(1L, 5L);
            assertEquals(3L, source.getSenderId());
            assertEquals(1, source.getMsgType());
            assertEquals("no voice", source.getContent());
            assertNull(mapper.declarationSource(2L, 5L));
            assertNull(mapper.declarationSource(1L, 7L));
            assertTrue(mapper.visibleSources(1L, ids, false, 4L).isEmpty());
            assertEquals(2, mapper.visibleSources(1L, ids, false, null).size());

            sql.execute("""
                    CREATE TEMPORARY TABLE im_global_bot_group_memory(group_id BIGINT,group_summary TEXT,group_rules TEXT,
                       key_facts TEXT,memory_tags TEXT,sample_messages TEXT,pending_samples INT,manual_locked BOOLEAN,
                       last_analyzed_at DATETIME(3),update_time DATETIME(3))
                    """);
            sql.execute("INSERT INTO im_global_bot_group_memory VALUES (1,'','','v1','',NULL,2,0,NULL,'2026-01-01')");
            var before = new ImGlobalBotGroupMemory();
            before.setUpdateTime(LocalDateTime.of(2026,1,1,0,0));
            before.setGroupSummary("");
            before.setGroupRules("");
            before.setMemoryTags("");
            before.setKeyFacts("v1");
            var next = new ImGlobalBotGroupMemory();
            next.setGroupId(1L);
            next.setGroupSummary("");
            next.setGroupRules("");
            next.setMemoryTags("");
            next.setKeyFacts("v2");
            next.setPendingSamples(1);
            next.setUpdateTime(before.getUpdateTime());
            assertEquals(1, mapper.applyAnalysis(next, before));
            try (var count = sql.executeQuery("SELECT pending_samples FROM im_global_bot_group_memory WHERE group_id=1"))
            {
                assertTrue(count.next());
                assertEquals(1, count.getInt(1));
            }
            assertEquals(0, mapper.applyAnalysis(next, before), "同一毫秒内也不能覆盖新内容");
            session.rollback();
        }
    }
}
