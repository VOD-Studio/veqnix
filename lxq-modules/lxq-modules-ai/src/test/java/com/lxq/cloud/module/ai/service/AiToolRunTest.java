package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.config.AiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.Map;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiToolRunTest
{
    private final AiProperties.Investigation settings = new AiProperties.Investigation();

    private AiTurnPlan plan(String question)
    {
        return AiTurnPlan.forQuestion(question, AiTurnIntent.detect(question), settings);
    }

    private ToolCallback callback(String name)
    {
        var cb = mock(ToolCallback.class);
        when(cb.getToolDefinition()).thenReturn(ToolDefinition.builder().name(name).description("test").inputSchema("{}").build());
        return cb;
    }

    @Test void budgetsAndFocusDoNotExpandPrivileges()
    {
        assertEquals(AiTurnPlan.Depth.QUICK, plan("你好").depth());
        assertEquals(AiTurnPlan.Depth.NORMAL, plan("查询我的简历").depth());
        assertEquals(AiTurnPlan.Depth.DEEP, plan("任务为什么还没完成？").depth());
        settings.setComplexTools(50);
        var complex = plan("深入复盘群任务为什么没有交付");
        assertEquals(AiTurnPlan.Depth.COMPLEX, complex.depth());
        assertEquals(16, complex.limit());
        assertTrue(complex.accepts("get_group_task_detail"));
        assertFalse(complex.accepts("findImContacts"));
        assertFalse(complex.accepts("queryDatabase"));
        var bot = plan("把研发群机器人昵称改成小云");
        assertTrue(bot.accepts("update_group_bot"));
        assertFalse(bot.accepts("update_my_group_nickname"));
        assertTrue(plan("把群任务和论坛帖子对比").accepts("searchForumPosts"));
    }

    @Test void suppliedFiguresAreAnalyzedWithoutAnUnrelatedBusinessSearch()
    {
        var comparison = plan("只根据以下数字复盘转化率下降的原因");
        assertEquals(AiTurnPlan.Depth.COMPLEX, comparison.depth());
        assertFalse(comparison.allowsTools());
        assertFalse(comparison.accepts("queryDatabase"));
        assertFalse(comparison.accepts("searchKnowledge"));
        assertTrue(plan("请查后台，复盘转化率下降的原因").allowsTools());
    }

    @Test void usesActualReceiptAndPreservesServerContext()
    {
        var trusted = new ToolContext(Map.of("userId", 41L));
        var run = new AiToolRun(plan("查群任务为什么卡住"), () -> {});
        var read = callback("list_group_collab");
        when(read.call(anyString(), same(trusted))).thenReturn("\"已确认 3 人\"");
        assertFalse(run.hasEvidence());
        assertEquals("已确认 3 人", run.guard(read, false, trusted).call("private-input", new ToolContext(Map.of("userId", 999L))));
        verify(read).call("private-input", trusted);
        assertTrue(run.hasEvidence());
        assertTrue(run.evidence().contains("已确认 3 人"));
        assertFalse(run.evidence().contains("private-input"));
        assertTrue(run.needsReview(AiTurnIntent.detect("查群任务为什么卡住"), "没有权限"));
        run.interrupted();
        assertFalse(run.needsReview(AiTurnIntent.detect("查群任务为什么卡住"), "没有权限"));
        assertTrue(run.evidence().contains("部分回执"));
    }

    @Test void declinedActionOnlyRecheckedBeforeWriteAndCannotBeRepeated()
    {
        String question = "请把群机器人昵称改成小云";
        var run = new AiToolRun(plan(question), () -> {});
        var intent = AiTurnIntent.detect(question);
        assertTrue(run.needsReview(intent, "无法操作"));
        var read = callback("list_my_groups");
        when(read.call("{}")).thenReturn("研发群");
        run.guard(read, false, null).call("{}");
        assertTrue(run.needsReview(intent, "没有权限"));
        assertFalse(run.needsReview(intent, "有两个同名群，请选择"));
        var write = callback("update_group_bot");
        when(write.call("{}")).thenThrow(new IllegalStateException("private"));
        var guarded = run.guard(write, true, null);
        assertTrue(guarded.call("{}").contains("未能确认"));
        assertTrue(guarded.call("{}").contains("禁止再次执行"));
        verify(write, times(1)).call("{}");
        assertFalse(run.needsReview(intent, "无法操作"));
        assertFalse(run.evidence().contains("private"));
    }

    @Test void noDataAndFailureRemainDistinctAndBudgetSurvivesVerification()
    {
        settings.setNormalTools(2);
        var run = new AiToolRun(plan("查询投票"), () -> {});
        var read = callback("list_group_collab");
        when(read.call("{}")).thenReturn("查询失败：暂时无法获取", "暂无可见投票");
        var guarded = run.guard(read, false, null);
        guarded.call("{}");
        assertFalse(run.hasEvidence());
        guarded.call("{}");
        assertTrue(run.hasEvidence());
        assertThrows(IllegalStateException.class, () -> guarded.call("{}"));
        verify(read, times(2)).call("{}");
    }

    @Test void cancellationAndReadOnlyReviewCannotBypassChecks()
    {
        var run = new AiToolRun(plan("修改群公告"), () -> { throw new CancellationException(); });
        var write = callback("update_group_announcement");
        assertThrows(CancellationException.class, () -> run.guard(write, true, null).call("{}"));
        verify(write, never()).call(anyString());
        assertFalse(run.wrote());
        assertFalse(run.canContinueReading());
    }

    @Test void duplicateReadsRespectScopeAndSpendBudgetButCreateNoSyntheticReceipts()
    {
        settings.setNormalTools(4);
        var check = mock(Runnable.class);
        var run = new AiToolRun(plan("查询投票"), check);
        var read = callback("read_group_messages");
        var guarded = run.guard(read, false, null);
        String first = "{\"keyword\":\"private-arg\",\"limit\":2}";
        String same = "{ \"limit\": 2, \"keyword\": \"private-arg\" }";
        String next = "{\"keyword\":\"other\",\"limit\":2}";
        when(read.call(first)).thenReturn("该群暂无匹配的可见聊天记录。");
        when(read.call(next)).thenReturn("[msgId=1] 小顾：他昨天说无权查看");
        assertTrue(guarded.call(first).contains("暂无匹配"));
        assertTrue(run.hasEvidence(), "空结果是一次有效查询");
        assertTrue(run.needsRecovery());
        assertTrue(guarded.call(same).contains("没有新增证据"));
        assertEquals(1, run.names().size());
        assertTrue(run.reviewInstruction().contains("沿用原回执"));
        assertFalse(run.reviewInstruction().contains("private-arg"));
        assertTrue(guarded.call(next).contains("小顾"));
        assertFalse(run.needsRecovery());
        assertTrue(run.canContinueReading());
        guarded.call(first);
        assertFalse(run.canContinueReading());
        assertFalse(run.needsRecovery());
        assertEquals(2, run.reads().size());
        verify(check, times(4)).run();
        verify(read, times(2)).call(anyString());
        verify(read, never()).call(same);
        assertThrows(AiToolRun.LimitReached.class, () -> guarded.call(next));

        var later = new AiToolRun(plan("查询投票"), () -> {});
        later.guard(read, false, null).call(first);
        verify(read, times(2)).call(first);
    }

    @Test void failedReadsCanChangeSourceWithoutDisclosingExceptionsOrLosingValidEvidence()
    {
        var run = new AiToolRun(plan("查询投票"), () -> {});
        var read = callback("list_group_collab");
        when(read.call("{}")).thenThrow(new IllegalStateException("private-exception"));
        var guarded = run.guard(read, false, null);
        assertTrue(guarded.call("{}").contains("核实参数"));
        assertFalse(run.hasEvidence());
        assertTrue(run.needsRecovery());
        guarded.call("{}");
        assertTrue(guarded.call("{}").contains("没有新增证据"));
        verify(read, times(2)).call("{}");
        assertFalse(run.reviewInstruction().contains("private-exception"));
        var other = callback("read_group_messages");
        when(other.call("{}")).thenReturn("部分任务不可见或读取失败，结果可能不完整。");
        var alternative = run.guard(other, false, null);
        assertTrue(alternative.call("{}").contains("仅能确认本次查询范围"));
        assertTrue(run.hasEvidence());
        assertTrue(run.needsRecovery());
        when(other.call("{\"limit\":5}")).thenReturn("已确认");
        assertEquals("已确认", alternative.call("{\"limit\":5}"));
        assertFalse(run.needsRecovery());
        assertEquals(2, run.reads().size());
    }

    @Test void accessDenialStopsReadsAndWritesRegardlessOfRemainingBudget()
    {
        for (boolean exception : new boolean[]{true, false})
        {
            var run = new AiToolRun(plan("查询投票"), () -> {});
            var read = callback("list_group_collab");
            if (exception)
                when(read.call("{}")).thenThrow(new RuntimeException(new SecurityException("private-exception")));
            else
                when(read.call("{}")).thenReturn("\"群协作查询失败：你不在该群中或群已解散\"");
            assertTrue(run.guard(read, false, null).call("{}").contains("不得改用其他工具"));
            assertFalse(run.hasEvidence());
            assertFalse(run.canContinueReading());
            assertFalse(run.needsRecovery());
            assertFalse(run.needsReview(AiTurnIntent.detect("修改群公告"), "无法操作"));
            var other = callback("read_group_messages");
            var write = callback("update_group_announcement");
            run.guard(other, false, null).call("{}");
            run.guard(write, true, null).call("{}");
            verify(other, never()).call(anyString());
            verify(write, never()).call(anyString());
            assertFalse(run.wrote());
            assertEquals(1, run.names().size());
            assertFalse(run.evidence().contains("private-exception"));
        }
    }

    @Test void noFurtherExternalCallsAfterAnyWriteOrCancellation()
    {
        var run = new AiToolRun(plan("修改群公告"), () -> {});
        var write = callback("update_group_announcement");
        when(write.call("{}")).thenReturn("已保存");
        var read = callback("get_group_overview");
        assertEquals("已保存", run.guard(write, true, null).call("{}"));
        assertFalse(run.canContinueReading());
        run.guard(read, false, null).call("{}");
        assertEquals("已保存", run.outcome());
        verify(read, never()).call(anyString());
        var cancelled = new AiToolRun(plan("查询投票"), () -> {});
        when(read.call("{}")).thenThrow(new CancellationException());
        assertThrows(CancellationException.class, () -> cancelled.guard(read, false, null).call("{}"));
        assertFalse(cancelled.canContinueReading());
        cancelled.guard(write, true, null).call("{}");
        verify(write, times(1)).call("{}");
    }
}
