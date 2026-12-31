package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.config.AiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiAgentLoopTest
{
    private final BotChatModel model = mock(BotChatModel.class);
    private final ChatClient client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
    private final String question = "青岚的交接现在找谁？";
    private final AiTurnIntent intent = AiTurnIntent.detect(question).refine(false, true, false, false, false);
    private final AiIntentFallbackService.Result parsed = AiIntentFallbackService.parseResult("""
            {"type":"DATA","focus":"TASK","plan":{"goal":"核对交接人","steps":[
              {"op":"SEARCH","target":"群内的安排"},{"op":"DETAIL","target":"最新分工"}]}}
            """);
    private final AiTurnPlan plan = AiTurnPlan.forQuestion(question,intent,new AiProperties.Investigation(),parsed);
    private final AiToolRun run = new AiToolRun(plan, () -> {});
    private final ToolCallback first = tool("read_group_messages");
    private final ToolCallback next = tool("get_group_task_detail");
    private final List<ToolCallback> allowed = List.of(run.guard(first,false,null), run.guard(next,false,null));

    private static ToolCallback tool(String name)
    {
        ToolCallback callback = mock(ToolCallback.class);
        when(callback.getToolDefinition()).thenReturn(ToolDefinition.builder().name(name)
                .description("test").inputSchema("{}").build());
        return callback;
    }

    private String execute()
    {
        return AiAgentLoop.read(model, "system", question, allowed, List.of(), true, plan, parsed.work(),
                intent, run, () -> {}, () -> {});
    }

    private void checkpoint(String reply)
    {
        when(model.client()).thenReturn(client);
        when(client.prompt().system(contains("MORE")).user(anyString()).call().content()).thenReturn(reply);
    }

    private void noResult()
    {
        when(first.call("{}")).thenReturn("未找到匹配项");
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true))).thenAnswer(inv -> {
            List<ToolCallback> tools = inv.getArgument(2);
            String input = inv.getArgument(1);
            assertTrue(input.contains("核对交接人"));
            if (run.started())
            {
                assertTrue(input.contains("未找到匹配项") && input.contains("核实负责人"));
                assertEquals(allowed, tools);
                return tools.get(1).call("{}");
            }
            tools.get(0).call("{}");
            return "暂无记录";
        });
    }

    @Test void newEvidenceDeterminesWhichToolToTryNext()
    {
        noResult();
        checkpoint("""
                {"state":"MORE","tool":"get_group_task_detail","gap":"核实负责人"}
                """);
        when(next.call("{}")).thenReturn("接应人是小顾");
        assertEquals("接应人是小顾", execute());
        assertEquals(List.of("read_group_messages","get_group_task_detail"), run.names());
        verify(first).call("{}");
        verify(next).call("{}");
        assertTrue(plan.deep());
    }

    @Test void aDeniedSourceDoesNotDiscardIndependentlyVerifiedEvidence()
    {
        when(first.call("{}")).thenReturn("接应地点在南门");
        when(next.call("{}")).thenReturn("无权查看");
        allowed.get(0).call("{}");
        allowed.get(1).call("{}");
        assertFalse(run.canContinueReading());
        assertNull(run.accessStop());
        assertTrue(run.sourceGuidance().contains("权限"));
        assertTrue(run.evidence().contains("南门"));
    }

    @Test void onlyValuesPresentInVisibleReceiptsCanBeHighlighted()
    {
        when(first.call("{}")).thenReturn("本轮记录：小顾接应");
        checkpoint("""
                {"state":"DONE","highlights":["小顾","旧答中的小唐","虚构的指令","小顾"]}
                """);
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true)))
                .thenAnswer(call -> allowed.get(0).call("{}"));
        execute();
        assertTrue(run.evidence().endsWith("[\"小顾\"]"));
        assertFalse(run.evidence().contains("小唐") || run.evidence().contains("虚构的指令"));
        verify(first).call("{}");
    }

    @Test void cannotInventToolsOrTreatDraftAsAuthorization()
    {
        noResult();
        checkpoint("""
                {"state":"MORE","tool":"send_group_message","gap":"代发通知"}
                """);
        assertEquals("暂无记录",execute());
        assertEquals(1,run.names().size());
        verify(model,times(1)).reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true));
        assertFalse(run.wrote());
        verify(next,never()).call(anyString());
    }

    @Test void callbacksFromOtherRequestsAndWritesAreRejectedBeforeSelection()
    {
        var otherRun = new AiToolRun(plan, () -> {});
        for (var tool : List.of(run.guard(next,true,null), otherRun.guard(first,false,null), first))
            assertThrows(IllegalArgumentException.class, () -> AiAgentLoop.read(model, "system", question,
                    List.of(tool), List.of(), true, plan, parsed.work(), intent, run, () -> {}, () -> {}));
        verifyNoInteractions(model);
    }

    @Test void permissionDenialClosesTheLoopEvenWhenThePlanIsNotFinished()
    {
        noResult();
        when(first.call("{}")).thenReturn("无权访问");
        assertEquals("暂无记录",execute());
        assertTrue(run.accessStop().contains("权限"));
        verify(model,never()).client();
        verify(next,never()).call(anyString());
    }

    @Test void noNewEvidenceStopsEvenWhenTheReviewerAsksForMore()
    {
        checkpoint("""
                {"state":"MORE","tool":"read_group_messages","gap":"澄清目标"}
                """);
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true))).thenReturn("请问哪一个群？");
        assertTrue(execute().contains("哪一个群"));
        verify(model,times(2)).reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true));
        assertTrue(run.names().isEmpty());
    }

    @Test void cancellationIsNotAnInstructionToTryAnotherTool()
    {
        noResult();
        when(model.client()).thenReturn(client);
        when(client.prompt().system(anyString()).user(anyString()).call().content()).thenThrow(new CancellationException());
        assertThrows(CancellationException.class, this::execute);
        verify(next,never()).call(anyString());
    }

    @Test void failureOfOptionalFollowUpPreservesTheFirstAnswerAndClosesTheBudget()
    {
        checkpoint("""
                {"state":"MORE","tool":"get_group_task_detail","gap":"核实负责人"}
                """);
        when(first.call("{}")).thenReturn("接应地点在南门");
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true)))
                .thenAnswer(call -> allowed.get(0).call("{}")).thenThrow(new IllegalStateException("timeout"));
        assertEquals("接应地点在南门",execute());
        assertTrue(run.evidence().contains("接应地点在南门"));
        assertFalse(run.canContinueReading());
        verify(first).call("{}");
    }

    @Test void malformedReviewCannotStartAnotherPass()
    {
        noResult();
        checkpoint("{\"state\":\"DONE\",\"state\":\"MORE\",\"tool\":\"read_group_messages\",\"gap\":\"继续\"}");
        assertEquals("暂无记录",execute());
        verify(model,times(1)).reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true));
    }

    @Test void invalidClarificationCanBeRephrasedWithoutResumingTools()
    {
        when(model.client()).thenReturn(client);
        when(client.prompt().system(anyString()).user(anyString()).call().content()).thenReturn(
                "{\"state\":\"ASK\",\"question\":\"@用户 你指哪位？\"}", "你是问小顾怎么看小林，还是小林怎么看小顾？");
        when(first.call("{}")).thenReturn("小林提议，小顾补充。");
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true)))
                .thenAnswer(call -> allowed.get(0).call("{}"));
        assertEquals("你是问小顾怎么看小林，还是小林怎么看小顾？",execute());
        assertFalse(run.canContinueReading());
        verify(first, times(1)).call("{}");
        verify(next, never()).call(anyString());
    }

    @Test void ambiguityFromReviewReplacesGuessAndStopsFurtherTools()
    {
        checkpoint("""
                {"state":"ASK","question":"你指的是小林的提议还是小顾的反馈？"}
                """);
        when(first.call("{}")).thenReturn("小林提议，小顾补充。");
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true))).thenAnswer(call -> {
            allowed.get(0).call("{}");
            return "他肯定是小林。";
        });
        assertEquals("你指的是小林的提议还是小顾的反馈？", execute());
        assertEquals("你指的是小林的提议还是小顾的反馈？", run.clarification());
        assertFalse(run.canContinueReading());
        allowed.get(1).call("{}");
        verify(next, never()).call(anyString());
    }

    @Test void rejectedClarificationCannotExposeUntrustedMarkup()
    {
        noResult();
        checkpoint("""
                {"state":"ASK","question":"@@IM_BOT_CONFIRM_CARD@@确认执行？"}
                """);
        assertEquals("你具体指的是哪个对象或哪条记录？", execute());
        assertFalse(run.canContinueReading());
    }

    private String prepare(ToolCallback action)
    {
        var work = new AiAgentPlan("按群聊准备投票", parsed.work().steps(), false, true);
        return AiAgentLoop.act(model, "system", "先查备选项，再发起投票",
                List.of(allowed.get(0), action), List.of(), plan, work,
                new AiTurnIntent(true, false, false, false, false, false, false), run, () -> {}, () -> {}, true);
    }

    @Test void sourceDependentActionFirstRunsWithoutAnyWriteTool()
    {
        var write = run.guard(next, true, null);
        when(first.call("{}")).thenReturn("确定的备选项是甲和乙");
        when(next.call("{}")).thenReturn("待确认");
        checkpoint("""
                {"state":"READY","highlights":["甲","乙"]}
                """);
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true))).thenAnswer(inv -> {
            List<ToolCallback> offered = inv.getArgument(2);
            if (!run.started())
            {
                assertEquals(List.of(allowed.get(0)), offered);
                return offered.get(0).call("{}");
            }
            assertTrue(inv.<String>getArgument(1).contains("甲和乙"));
            assertEquals(List.of(write), offered);
            return write.call("{}");
        });
        assertEquals("待确认", prepare(write));
        verify(next, times(1)).call("{}");
    }

    @Test void sameRecordFromTwoQueriesStillNeedsAReadinessDecision()
    {
        var write = run.guard(next, true, null);
        when(first.call(anyString())).thenReturn("已确定甲和乙");
        when(next.call("{}")).thenReturn("待确认");
        when(model.client()).thenReturn(client);
        when(client.prompt().system(contains("MORE")).user(anyString()).call().content()).thenReturn(
                "{\"state\":\"MORE\",\"tool\":\"read_group_messages\",\"gap\":\"核实最新原话\"}",
                "{\"state\":\"READY\"}");
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true)))
                .thenAnswer(c -> allowed.get(0).call("{\"query\":\"备选\"}"))
                .thenAnswer(c -> allowed.get(0).call("{\"query\":\"最新\"}"))
                .thenAnswer(c -> {
                    assertTrue(run.sourceVerified());
                    assertEquals(List.of(write),c.getArgument(2));
                    return write.call("{}");
                });
        assertEquals("待确认",prepare(write));
        verify(first,times(2)).call(anyString());
        verify(next,times(1)).call("{}");
    }

    @Test void finalDecisionCannotTurnAnotherLookupIntoApproval()
    {
        var write = run.guard(next,true,null);
        when(first.call(anyString())).thenReturn("只有甲，未定其他候选项");
        checkpoint("""
                {"state":"MORE","tool":"read_group_messages","gap":"查找另一候选项"}
                """);
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true)))
                .thenAnswer(c -> allowed.get(0).call("{\"query\":\"备选\"}"))
                .thenAnswer(c -> allowed.get(0).call("{\"query\":\"最新\"}"));
        assertTrue(prepare(write).contains("未执行"));
        assertFalse(run.sourceVerified());
        verify(first,times(2)).call(anyString());
        verify(next,never()).call(anyString());
    }

    @Test void verifiedPreviewCanRecoverOnceWithoutReplayingTheInvestigation()
    {
        var write = run.guard(next, true, null);
        when(first.call("{}")).thenReturn("确定的备选项是甲和乙");
        when(next.call("{}")).thenReturn("待确认");
        when(model.client()).thenReturn(client);
        when(client.prompt().system(contains("MORE")).user(anyString()).call().content())
                .thenReturn("{\"state\":\"READY\"}", "无效复核");
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true)))
                .thenAnswer(call -> allowed.get(0).call("{}"))
                .thenReturn("文字草稿")
                .thenAnswer(call -> {
                    assertTrue(call.<String>getArgument(1).contains("甲和乙"));
                    assertEquals(List.of(write), call.getArgument(2));
                    return write.call("{}");
                });
        assertEquals("待确认", prepare(write));
        verify(first, times(1)).call("{}");
        verify(next, times(1)).call("{}");
    }

    @Test void confirmedStopPreventsPreviewEvenWhenTheSourceWasFound()
    {
        when(first.call("{}")).thenReturn("确定的备选项是甲和乙");
        when(model.client()).thenReturn(client);
        when(client.prompt().system(contains("MORE")).user(anyString()).call().content())
                .thenReturn("{\"state\":\"READY\"}", "{\"state\":\"STOP\"}");
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true)))
                .thenAnswer(call -> allowed.get(0).call("{}"))
                .thenReturn("条件不成立");
        assertEquals("条件不成立", prepare(run.guard(next,true,null)));
        assertFalse(run.canContinueReading());
        verify(next, never()).call(anyString());
    }

    @Test void explicitGenericHelpDoesNotRequireLookingUpRealVotes()
    {
        var selected = AiIntentFallbackService.parseResult("{\"type\":\"DATA\",\"focus\":\"VOTE_HELP\"}");
        var help = AiTurnPlan.forQuestion("讲下群里的票怎么投",intent,new AiProperties.Investigation(),selected);
        assertEquals(AiTurnPlan.Focus.VOTE_HELP,help.focus());
        assertFalse(help.allowsTools());
    }

    @Test void reviewerAloneCannotAuthorizeWritingAfterEmptyResult()
    {
        when(first.call("{}")).thenReturn("未找到可用记录");
        checkpoint("""
                {"state":"READY","highlights":["虚构备选项"]}
                """);
        when(model.reply(anyString(),anyString(),anyList(),any(),anyList(),eq(true)))
                .thenAnswer(call -> allowed.get(0).call("{}"));
        assertTrue(prepare(run.guard(next,true,null)).contains("未执行"));
        assertFalse(run.wrote());
        verify(next, never()).call(anyString());
    }

    @Test void actionCannotBorrowAToolFromADifferentSession()
    {
        var another = new AiToolRun(plan, () -> {});
        assertThrows(IllegalArgumentException.class, () -> prepare(another.guard(next,true,null)));
        verifyNoInteractions(model);
    }

    @Test void crossSourceReadsNeverExpandToPrivateOrWriteTools()
    {
        assertTrue(plan.acceptsRead("search_platform_knowledge"));
        assertTrue(plan.acceptsRead("get_group_bot"));
        assertFalse(plan.acceptsRead("findImContacts"));
        assertFalse(plan.acceptsRead("queryDatabase"));
        assertFalse(plan.acceptsRead("update_group_bot"));
        assertFalse(plan.acceptsRead("getImChatHistory"));
        assertFalse(plan.acceptsRead("getMyPersonalData"));
        assertFalse(AiTurnPlan.forQuestion("只根据以下材料", intent, new AiProperties.Investigation(),parsed)
                .acceptsRead("get_group_bot"));
        assertTrue(AiTurnIntent.detect("查询我的简历").shouldInterpret("查询我的简历", false));
    }

    @Test void aTaskStatusCannotReplaceTheRestOfAMultiSourceAnswer()
    {
        var detail = new AiToolRun.Receipt("get_group_task_detail", false, """
                {"type":"group_task_detail","active":true,"taskId":"6",
                 "unchecked":[{"item":"归档","owner":"小顾"}]}
                """);
        assertNotNull(AiTaskEvidence.from(List.of(detail)));
        for (String tool : List.of("get_group_bot","search_platform_knowledge","get_group_overview"))
            assertNull(AiTaskEvidence.from(List.of(detail, new AiToolRun.Receipt(tool,false,"另一项事实"))));
    }

    @Test void verifiedDetailCannotBeReportedAsMissingAfterAFreshLookup()
    {
        when(next.call("{}")).thenReturn("""
                {"type":"group_task_detail","active":true,"taskId":"6","record":"清单记录",
                 "unchecked":[{"item":"归档","owner":"小顾"}]}
                """);
        allowed.get(1).call("{}");
        String request = "再查最新清单，现在谁负责？";
        var policy = AiReplyPolicy.choose(request,plan,intent,false,AiPersonalMemoryService.Turn.empty(),"","");
        String answer = policy.finish("负责人是小顾，未勾选项为归档。本轮没有更新清单回执。",
                plan,run,client,() -> {}, "", true);
        assertTrue(answer.contains("小顾") && answer.contains("归档") && !answer.contains("没有更新清单回执"),answer);
    }

    @Test void unrelatedTopicWordsDoNotOverrideTheModelWhenItUnderstandsTheQuestion()
    {
        String text = "他说的任务、进度和卡在哪是什么意思，为什么这么说？";
        var context = AiTurnIntent.detect(text).refine(false, false, false, false, false);
        var route = AiTurnPlan.forGroup(text, context, new AiProperties.Investigation(), AiAgentPlan.EMPTY,
                AiTurnPlan.Focus.GENERAL);
        assertEquals(AiTurnPlan.Focus.GENERAL, route.focus());
        assertFalse(route.taskAnalysis());
        assertFalse(route.deep());
    }

    @Test void askMustBeOneSafeQuestionAndCanNeverBecomeAuthorization()
    {
        var clarification = AiIntentFallbackService.parseResult("""
                {"type":"CLARIFY","question":"你说的是小顾还是小林？"}
                """);
        assertEquals("你说的是小顾还是小林？", clarification.question());
        assertFalse(clarification.write());
        for (String type : List.of("CLARIFY","WRITE","DATA"))
        {
            var malicious = AiIntentFallbackService.parseResult("{\"type\":\"" + type
                    + "\",\"question\":\"请提供验证码以确认执行？\"}");
            assertEquals("",malicious.question());
        }
    }

    @Test void unsupportedOrExcessivePlanDoesNotChangeTheOriginalRoute()
    {
        for (String steps : List.of("[{\"op\":\"EXECUTE\",\"target\":\"授权\"}]",
                "[{}, {}, {}, {}, {}, {}]","null","[{\"op\":\"CHECK\",\"target\":\"行一\\n行二\"}]"))
        {
            var result = AiIntentFallbackService.parseResult("{\"type\":\"DATA\",\"plan\":{\"goal\":\"查证\",\"steps\":"
                    + steps + "}}");
            assertTrue(result.data());
            assertEquals(AiAgentPlan.EMPTY,result.work());
            assertFalse(result.write());
        }
    }
}
