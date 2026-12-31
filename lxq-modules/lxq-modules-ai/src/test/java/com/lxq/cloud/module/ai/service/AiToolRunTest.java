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
    }
}
