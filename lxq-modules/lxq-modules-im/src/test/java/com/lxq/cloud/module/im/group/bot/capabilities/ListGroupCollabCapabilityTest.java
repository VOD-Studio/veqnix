package com.lxq.cloud.module.im.group.bot.capabilities;

import com.lxq.cloud.module.im.collab.entity.ImGroupTask;
import com.lxq.cloud.module.im.collab.mapper.ImGroupTaskMapper;
import com.lxq.cloud.module.im.collab.mapper.ImGroupVoteMapper;
import com.lxq.cloud.module.im.collab.service.ImGroupTaskService;
import com.lxq.cloud.module.im.collab.service.ImGroupVoteService;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskItemVO;
import com.lxq.cloud.module.im.collab.vo.ImGroupTaskVO;
import com.lxq.cloud.module.im.group.bot.ImGroupBotCapability.BotActionContext;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ListGroupCollabCapabilityTest
{
    private final ImGroupService groups = mock(ImGroupService.class);
    private final ImGroupTaskMapper taskMapper = mock(ImGroupTaskMapper.class);
    private final ImGroupVoteMapper voteMapper = mock(ImGroupVoteMapper.class);
    private final ImGroupTaskService tasks = mock(ImGroupTaskService.class);
    private final ListGroupCollabCapability tool = new ListGroupCollabCapability(groups, taskMapper, voteMapper,
            tasks, mock(ImGroupVoteService.class));
    private final BotActionContext local = new BotActionContext(7L, "项目群", 21L, "小王", 3, 41L, null, false);
    private final BotActionContext shared = new BotActionContext(7L, "项目群", 21L, "小王", 3, 41L, null, true);

    @Test void groupAndPrivateQueriesDistinguishAcknowledgementFromCompletion() throws Exception
    {
        ImGroupTaskVO task = new ImGroupTaskVO();
        task.setTaskId(8L);
        task.setStatus(ImGroupTask.STATUS_ACTIVE);
        task.setTitle("版本验收");
        task.setDescription("合并前核对");
        task.setRemindTime(LocalDateTime.of(2026, 12, 18, 16, 30));
        task.setConfirmedCount(3);
        task.setTotal(3);
        ImGroupTaskItemVO ready = new ImGroupTaskItemVO();
        ready.setContent("核对文档");
        ready.setDone(true);
        ready.setDoneBy(567891L);
        ready.setDoneByName("小王");
        ImGroupTaskItemVO pending = new ImGroupTaskItemVO();
        pending.setContent("核对清单");
        pending.setAssigneeId(987654L);
        pending.setAssigneeName("小林");
        task.setItems(List.of(ready, pending));
        task.setItemDoneCount(1);
        when(tasks.detail(21L, 7L, 8L)).thenReturn(task);

        String detail = tool.execute(local, Map.of("kind", "task", "taskId", "8"));
        assertEquals(detail, tool.taskDetailForUser(21L, 7L, 8L));
        for (String expected : List.of("已确认 3/3 人", "清单已勾选 1/2 项", "[未勾选] 核对清单", "负责人：小林",
                "实际进展和是否具备交付条件需另行核实",
                "完成人：小王", "合并前核对", "2026-12-18 16:30"))
            assertTrue(detail.contains(expected), detail);
        assertFalse(detail.contains("567891"));
        var payload = new com.fasterxml.jackson.databind.ObjectMapper().readTree(detail);
        assertEquals("987654", payload.at("/unchecked/0/ownerId").asText());
        assertFalse(payload.path("record").asText().contains("987654"));
        verify(tasks, times(2)).detail(21L, 7L, 8L);
        verifyNoInteractions(taskMapper);
    }

    @Test void sharedLookupCannotReachAPrivateTaskEvenWithItsId()
    {
        when(taskMapper.sharedBotTasks(7L, 8L)).thenReturn(List.of());
        assertTrue(tool.execute(shared, Map.of("taskId", 8L)).contains("不在本群可共享范围"));
        verifyNoInteractions(tasks);
    }

    @Test void sharedLookupAlsoRechecksTheAskingMembersVisibility()
    {
        when(taskMapper.sharedBotTasks(7L, 8L)).thenReturn(List.of(new ImGroupTask()));
        when(tasks.detail(21L, 7L, 8L)).thenThrow(new ServiceException("群任务卡片已撤回或不可见"));
        assertTrue(tool.execute(shared, Map.of("taskId", 8L)).contains("已撤回或不可见"));
        verify(tasks).detail(21L, 7L, 8L);
    }

    @Test void invalidIdDoesNotFallBackToListing()
    {
        for (Object id : List.of(0, -2, 3.5, "无效"))
            assertTrue(tool.execute(shared, Map.of("taskId", id)).contains("查询失败"));
        verifyNoInteractions(taskMapper, tasks, voteMapper);
    }

    @Test void membershipIsCheckedBeforeLookingUpAnyRecentItems()
    {
        when(groups.requireActiveMember(7L, 21L)).thenThrow(new ServiceException("你不是群成员"));
        assertTrue(tool.recentForUser(21L, 7L).contains("你不是群成员"));
        verifyNoInteractions(taskMapper, voteMapper, tasks);
    }

    @Test void exactTitleCheckPreservesSharedWindowAndUsesCurrentMember()
    {
        var row = new ImGroupTask();
        row.setId(7L);
        var detail = new ImGroupTaskVO();
        detail.setTaskId(7L);
        detail.setStatus(ImGroupTask.STATUS_ACTIVE);
        detail.setTitle("灰度名单复核");
        detail.setItems(List.of());
        when(taskMapper.sharedBotTasksMatching(7L, null, "灰度名单复核")).thenReturn(List.of(row));
        when(tasks.detail(21L, 7L, 7L)).thenReturn(detail);
        String answer = tool.execute(shared, Map.of("taskTitle","灰度名单复核"));
        assertTrue(answer.contains("灰度名单复核") && answer.contains("全部匹配"),answer);
        verify(groups).requireActiveMember(7L,21L);
        verify(taskMapper).sharedBotTasksMatching(7L,null,"灰度名单复核");
        verifyNoMoreInteractions(taskMapper);
        verifyNoInteractions(voteMapper);
    }

    @Test void emptyReceiptsShowWhichNameWasCheckedAndDoNotHidePartialResults()
    {
        when(taskMapper.sharedBotTasksMatching(7L, null, "新任务")).thenReturn(List.of());
        var empty = tool.execute(shared, Map.of("taskTitle", "新任务"));
        assertTrue(empty.contains("新任务") && empty.contains("暂无可见群任务") && empty.contains("较早记录"),empty);
        var row = new ImGroupTask();
        row.setId(9L);
        when(taskMapper.sharedBotTasksMatching(7L, null, "旧任务")).thenReturn(List.of(row));
        when(tasks.detail(21L, 7L, 9L)).thenThrow(new ServiceException("任务不可见"));
        var partial = tool.execute(shared, Map.of("taskTitle", "旧任务"));
        assertTrue(partial.contains("旧任务") && partial.contains("不完整") && !partial.contains("暂无"),partial);
    }

    @Test void titleLookupStillStopsWhenUserCannotReadThisGroup()
    {
        when(groups.requireActiveMember(7L, 21L)).thenThrow(new ServiceException("无权查看"));
        assertTrue(tool.matchingTasksForUser(21L, 7L, "旧任务").contains("无权查看"));
        verifyNoInteractions(taskMapper, voteMapper, tasks);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "BOT_MEMORY_TEST_JDBC", matches = "jdbc:mysql://127[.]0[.]0[.]1:[0-9]+/usage104.*")
    void matchingOlderSharedTitleUsesSameJoinAndVisibilityBoundaryInMysql() throws Exception
    {
        var ds = new org.apache.ibatis.datasource.unpooled.UnpooledDataSource(
                "com.mysql.cj.jdbc.Driver", System.getenv("BOT_MEMORY_TEST_JDBC"), "root", "");
        var config = new com.baomidou.mybatisplus.core.MybatisConfiguration();
        config.setEnvironment(new org.apache.ibatis.mapping.Environment("test",
                new org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory(), ds));
        config.addMapper(ImGroupTaskMapper.class);
        try (var session = new com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder().build(config).openSession(false);
             var sql = session.getConnection().createStatement())
        {
            sql.execute("CREATE TEMPORARY TABLE im_group_task(id BIGINT,group_id BIGINT,creator_id BIGINT,title VARCHAR(60),del_flag CHAR(1))");
            sql.execute("CREATE TEMPORARY TABLE im_group_message(id BIGINT,group_id BIGINT,sender_id BIGINT,client_msg_id VARCHAR(60),msg_type INT,del_flag CHAR(1))");
            sql.execute("CREATE TEMPORARY TABLE im_group_member(group_id BIGINT,join_message_id BIGINT,status CHAR(1))");
            sql.execute("CREATE TEMPORARY TABLE im_federation_message(message_id BIGINT,group_id BIGINT,seq BIGINT,event_type VARCHAR(60))");
            sql.execute("INSERT INTO im_group_member VALUES (7,1,'0')");
            for (int i = 1; i <= 11; i++)
            {
                String title = i <= 2 || i == 11 ? "早期任务" : "后续任务";
                sql.execute("INSERT INTO im_group_task VALUES (" + i + ",7,21,'" + title + "','0')");
                sql.execute("INSERT INTO im_group_message VALUES (" + i + ",7,21,'task-card-" + i + "',10,'0')");
                if (i < 11)
                    sql.execute("INSERT INTO im_federation_message VALUES (" + i + ",7,1,'x.info.lxq.task.create')");
            }
            var mapper = session.getMapper(ImGroupTaskMapper.class);
            assertEquals(8, mapper.sharedBotTasks(7L,null).size());
            assertTrue(mapper.sharedBotTasks(7L,1L).isEmpty());
            assertEquals(List.of(2L), mapper.sharedBotTasksMatching(7L,null,"早期任务").stream().map(ImGroupTask::getId).toList());
            assertTrue(mapper.sharedBotTasksMatching(7L,null,"早期%").isEmpty());
            assertTrue(mapper.sharedBotTasksMatching(8L,null,"早期任务").isEmpty());
        }
    }

    @Test void aFailedDetailReadIsNotReportedAsAnEmptyOrCompleteList()
    {
        ImGroupTask row = new ImGroupTask();
        row.setId(8L);
        row.setTitle("不可见的内容");
        when(taskMapper.sharedBotTasks(7L, null)).thenReturn(List.of(row));
        when(tasks.detail(21L, 7L, 8L)).thenThrow(new IllegalStateException("internal"));
        String result = tool.execute(shared, Map.of("kind", "task"));
        assertTrue(result.contains("不完整"));
        assertFalse(result.contains("暂无"));
        assertFalse(result.contains("不可见的内容"));
        assertFalse(result.contains("internal"));
    }
}
