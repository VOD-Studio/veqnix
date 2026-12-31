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
