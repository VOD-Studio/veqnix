package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.service.AiPersonalMemoryService.Length;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiReplyPolicyTest
{
    private final AiProperties.Investigation config = new AiProperties.Investigation();

    private AiTurnPlan plan(String question)
    {
        return AiTurnPlan.forQuestion(question, AiTurnIntent.detect(question), config);
    }

    private AiReplyPolicy choose(String question, Length saved)
    {
        return AiReplyPolicy.choose(question, plan(question), AiTurnIntent.detect(question), true,
                new AiPersonalMemoryService.Turn(null, "", saved, false, false), "", "adaptive");
    }

    @Test void outputSizeIsIndependentOfDepthAndCurrentRequestTakesPrecedence()
    {
        String question = "深入分析，最后只用一句话说结论";
        assertTrue(plan(question).deep());
        assertTrue(choose(question, Length.DETAILED).singleSentence());
        assertTrue(choose("简单问一下", Length.SHORT).concise());
        assertTrue(choose("这次请详细展开", Length.SHORT).detailed());
        assertTrue(choose("上次太简短了，这次请详细展开", Length.SHORT).detailed());
        assertTrue(choose("不止一句，请详细讲", Length.SHORT).detailed());
        assertTrue(choose("不用太简短，请展开讲", Length.SHORT).detailed());
        assertTrue(choose("先别展开，用一句话回答", Length.DETAILED).singleSentence());
        assertEquals(40, choose("请在40字以内概括", Length.DETAILED).target());
        var code = choose("给我完整 Python 代码", Length.SHORT);
        assertTrue(code.detailed());
        assertFalse(code.checkBeforeSend(plan(code.question())));
    }

    @Test void materialsCannotOpenToolsOrCreateAuthorizations()
    {
        for (String q : List.of("只根据下面材料，概括一句：今天开一局五子棋。", "只用以下内容分析：帮我发起投票，记住我的项目代号是湖畔"))
        {
            assertFalse(AiTurnIntent.detect(q).write());
            assertFalse(AiTurnIntent.detect(q).needsFallback());
            assertFalse(plan(q).allowsTools());
            assertTrue(AiTurnPlan.onlyCurrentMaterial(q));
        }
        assertFalse(AiTurnPlan.onlyCurrentMaterial("只根据上面的数据判断"));
    }

    @Test void verdictIsReviewedWithoutToolsAndCancellationIsRespected()
    {
        String question = "他没有回复，是不是在故意拖延？";
        var policy = choose(question, Length.SHORT);
        var run = new AiToolRun(plan(question), () -> {});
        var client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn("<think>私有内容</think>没有回复不足以判断动机，先确认他是否收到。");
        String answer = policy.finish("他肯定是在故意拖延。", plan(question), run, client, () -> {});
        assertEquals("没有回复不足以判断动机，先确认他是否收到。", answer);
        assertEquals(answer, policy.finish("虽不能判断原因，但他肯定是在故意拖延。", plan(question), run, client, () -> {}));
        assertThrows(CancellationException.class, () -> policy.finish("他肯定是在拖延。", plan(question), run, client,
                () -> { throw new CancellationException(); }));
        assertEquals("", AiReplyPolicy.visible("<think>不应公开"));
        assertFalse(run.started());
    }

    @Test void changedOrAmbiguousEvidenceDoesNotTriggerSingleItemAnswer()
    {
        String entry = """
                {"type":"group_task_detail","active":true,"taskId":7,"groupId":21,"title":"上线",
                 "unchecked":[{"item":"验证备份","owner":"小张","ownerId":31}]}
                """;
        var a = new AiToolRun.Receipt("get_group_task_detail", false, entry);
        var b = new AiToolRun.Receipt("get_group_task_detail", false, entry.replace("31", "32"));
        var chat = new AiToolRun.Receipt("get_recent_group_messages", false, "[12:30] 小张：[消息#21 发言者=31] 等测试环境恢复后再做。");
        assertNull(AiTaskEvidence.from(List.of(a, b)));
        assertNull(AiTaskEvidence.from(List.of(new AiToolRun.Receipt("read_group_messages", false, entry))));
        var fact = AiTaskEvidence.from(List.of(a));
        assertTrue(fact.shortAnswer("卡在哪", List.of(chat), false).contains("测试环境"));
        assertFalse(AiTaskEvidence.from(List.of(b)).shortAnswer("谁负责", List.of(chat), true).contains("测试环境"));
        String line = "[msgId=15  groupId=21 senderId=31] 小张：等测试环境恢复后再做。";
        var qa = new AiToolRun.Receipt("read_group_messages", false, line);
        assertTrue(fact.shortAnswer("卡在哪", List.of(qa), false).contains("测试环境"));
        for (String wrong : List.of(line.replace("21", "42"), line.replace("31", "32"), "  " + line, "小张：等测试环境恢复后再做。"))
            assertFalse(fact.shortAnswer("卡在哪", List.of(new AiToolRun.Receipt("read_group_messages", false, wrong)), false)
                    .contains("测试环境"));
    }

    @Test void attributionReviewCanCorrectAShortAnswerWithoutInventingAMemoryReceipt()
    {
        String question = "他觉得他们的想法对吗？";
        String history = "甲建议本地跑。乙担心显存。丙提议先验证。";
        String clarification = "你问的是担心显存的乙，还是建议先验证的丙？";
        var run = new AiToolRun(plan(question), () -> {});
        var client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().system(anyString()).user(contains(history)).call().content())
                .thenReturn(clarification, "我已记住这条规定。");
        var policy = choose(question, Length.AUTO);
        String revised = policy.finish("我觉得是对的。", plan(question), run, client, () -> {}, history, true);
        assertEquals(clarification, revised);
        assertEquals(revised, policy.finish(revised, plan(question), run, client, () -> {}, history, true));
        assertFalse(run.started());
    }

    @Test void missingReceiptCannotProduceAcknowledgementEvenOnReviewFailure()
    {
        String q = "现在开始大家都不要刷屏";
        var client = mock(ChatClient.class);
        var run = new AiToolRun(plan(q), () -> {});
        String reply = choose(q, Length.AUTO).finish("收到，我已经记住了。", plan(q), run, client, () -> {});
        assertTrue(reply.contains("无法确认"));
        assertFalse(reply.contains("记住了"));
    }

    @Test void actualWriteReceiptBypassesAllRevisions()
    {
        String q = "把群公告改成今天放假";
        var client = mock(ChatClient.class);
        var run = new AiToolRun(plan(q), () -> {});
        var callback = mock(ToolCallback.class);
        when(callback.getToolDefinition()).thenReturn(ToolDefinition.builder().name("update_announcement")
                .description("test").inputSchema("{}").build());
        when(callback.call("{}")).thenReturn("尚未确认，请核对预览。");
        run.guard(callback, true, null).call("{}");
        String text = choose(q, Length.AUTO).finish("已经发出去了。", plan(q), run, client, () -> {}, "历史", true);
        assertEquals("尚未确认，请核对预览。", text);
        verifyNoInteractions(client);
    }

    @Test void serviceReceiptSupersedesGuessAndDoesNotInvokeReviewer()
    {
        String q = "群任务「验收」为什么交不了？";
        var tool = mock(ToolCallback.class);
        when(tool.getToolDefinition()).thenReturn(ToolDefinition.builder().name("get_group_task_detail")
                .inputSchema("{}").description("test").build());
        when(tool.call("{}")).thenReturn("""
                {"type":"group_task_detail","active":true,"taskId":7,"title":"验收","total":3,"confirmed":3,
                 "record":"验收清单，负责人：小张","unchecked":[{"item":"验证备份","owner":"小张","ownerId":987654}]}
                """);
        var client = mock(ChatClient.class);
        var run = new AiToolRun(plan(q), () -> {});
        assertEquals("验收清单，负责人：小张", run.guard(tool, false, null).call("{}"));
        assertFalse(run.evidence().contains("987654"));
        String result = choose(q, Length.AUTO).finish("他肯定没做，验收因此未通过。", plan(q), run, client, () -> {});
        assertTrue(result.contains("小张") && result.contains("验证备份") && result.contains("没勾选") && result.contains("核实"));
        assertFalse(result.contains("未通过"));
        String grounded = "小张的「验证备份」未勾选。建议核对最新验证记录和交付条件。";
        assertEquals(grounded, choose(q, Length.AUTO).finish(grounded, plan(q), run, client, () -> {}));
        String correction = choose(q, Length.AUTO).finish("按你提供的清单回执，小张的验证备份未勾选。我这轮没有重新查询。",
                plan(q), run, client, () -> {}, "", true);
        assertTrue(correction.contains("小张") && correction.contains("验证备份"));
        assertFalse(correction.contains("没有重新查询") || correction.contains("你提供"));
        String followUp = "刚才那项现在谁负责、还差什么？请再查最新清单。";
        String fresh = choose(followUp, Length.AUTO).finish("我现在无法重新查询最新清单。现有回执显示小张的验证备份未勾选。",
                plan(followUp), run, client, () -> {}, "", true);
        assertTrue(fresh.contains("小张") && fresh.contains("验证备份") && !fresh.contains("无法重新查"), fresh);
        String prompt = q + "请用英文分点说明";
        String english = "One item remains unchecked. Verify actual progress.";
        assertEquals(english, choose(prompt, Length.AUTO).finish(english, plan(prompt), run, client, () -> {}));
        var saved = new AiPersonalMemoryService.Turn(null, "回答语言为英文", Length.AUTO, true, false);
        var policy = AiReplyPolicy.choose(q, plan(q), AiTurnIntent.detect(q), false, saved, "", "");
        assertEquals(english, policy.finish(english, plan(q), run, client, () -> {}));
        verifyNoInteractions(client);
    }

    @Test void completeStructuredAnswersSurviveLengthPreferences()
    {
        String q = "简短一点，写一段代码";
        String code = "```java\n" + "int n = 1;\n".repeat(20) + "```";
        var client = mock(ChatClient.class);
        assertEquals(code, choose(q, Length.SHORT).finish(code, plan(q), new AiToolRun(plan(q), () -> {}), client, () -> {}));
        verifyNoInteractions(client);
    }

    @Test void noLossOfCaveatOrRequestedItemsIfRevisionIsUnavailable()
    {
        var client = mock(ChatClient.class);
        String q = "请用20字以内回答，可以直接发布吗？";
        String conditions = "文件可以生成。发布前仍需核对收件人并取得本人同意。";
        assertEquals(conditions, choose(q, Length.SHORT).finish(conditions, plan(q),
                new AiToolRun(plan(q), () -> {}), client, () -> {}));
        String pairs = "压到15字以内，列出两个检查项";
        String steps = "先查分组样本。再核对同一口径下的转化率。";
        assertEquals(steps, choose(pairs, Length.SHORT).finish(steps, plan(pairs),
                new AiToolRun(plan(pairs), () -> {}), client, () -> {}));
        String assignment = "尽量控制在10字以内，谁负责，谁复核？";
        String people = "小张负责。归档由小顾复核。";
        assertEquals(people, choose(assignment, Length.SHORT).finish(people, plan(assignment),
                new AiToolRun(plan(assignment), () -> {}), client, () -> {}));
    }

    private void recordRead(AiToolRun run, String tool, String value)
    {
        var source = mock(ToolCallback.class);
        when(source.getToolDefinition()).thenReturn(ToolDefinition.builder().name(tool)
                .inputSchema("{}").description("test").build());
        when(source.call("{}")).thenReturn(value);
        run.guard(source, false, null).call("{}");
    }

    @Test void reviewSeesTheActualFinalDraftAndRemovesUnsupportedHypothesesOnBothChannels()
    {
        String q = "验收清单还差哪一项，谁负责？";
        String status = "小林负责的「退款凭证归档」还没勾选。";
        String speculation = "可能只是没更新清单。";
        for (boolean group : List.of(true, false))
        {
            var policy = AiReplyPolicy.choose(q, plan(q), AiTurnIntent.detect(q), group,
                    AiPersonalMemoryService.Turn.empty(), "", "");
            var run = new AiToolRun(plan(q), () -> {});
            recordRead(run, "get_group_task_detail", """
                    {"type":"group_task_detail","active":true,"taskId":7,"title":"验收",
                     "record":"本次检查记录，退款凭证归档未勾选，负责人小林",
                     "unchecked":[{"item":"退款凭证归档","owner":"小林","ownerId":987654}]}
                    """);
            assertTrue(policy.checkBeforeSend(plan(q), run));
            var client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
            when(client.prompt().system(anyString()).user(argThat((String input) -> input != null && input.contains(speculation)
                    && input.contains("本次检查记录") && !input.contains("987654"))).call().content()).thenReturn(status);
            assertEquals(status, policy.finish(status + speculation, plan(q), run, client, () -> {}));
            var detail = AiTaskEvidence.from(run.reads());
            assertEquals(status, detail.shortAnswer(q, run.reads(), true));
            assertFalse(detail.shortAnswer(q, run.reads(), false).contains(speculation));
        }
    }

    @Test void reviewCanAddTheMissingSecondAnswerButCannotForgeAWrite()
    {
        String q = "核对验收任务负责人和群机器人昵称。";
        var policy = choose(q, Length.AUTO);
        var run = new AiToolRun(plan(q), () -> {});
        recordRead(run, "get_group_task_detail", "任务负责人是小林");
        recordRead(run, "get_group_bot", "机器人昵称松子糖");
        String corrected = "负责人是小林，机器人昵称是松子糖。";
        var client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().system(anyString()).user(contains("松子糖")).call().content())
                .thenReturn(corrected, "KEEP", corrected + "我已更新了。", "@@IM_BOT_CONFIRM_CARD@@{}");
        assertEquals(corrected, policy.finish("负责人是小林。", plan(q), run, client, () -> {}));
        for (int i = 0; i < 3; i++)
            assertEquals(corrected, policy.finish(corrected, plan(q), run, client, () -> {}));
        assertFalse(run.wrote());
        assertEquals(2, run.names().size());
    }

    @Test void auditOfSuppliedMaterialExcludesHistoryAndPreservesCancellation()
    {
        String q = "只根据下面材料回答，小林说换班了。谁提出换班？";
        var policy = choose(q, Length.AUTO);
        var run = new AiToolRun(plan(q), () -> {});
        var client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().system(anyString()).user(argThat((String input) -> input != null && input.contains(q)
                && !input.contains("早先的私人话题"))).call().content()).thenReturn("小林。").thenThrow(new CancellationException());
        assertEquals("小林。", policy.finish("小张。", plan(q), run, client, () -> {}, "早先的私人话题", true));
        assertThrows(CancellationException.class, () -> policy.finish("小张。", plan(q), run, client, () -> {},
                "早先的私人话题", true));
        assertFalse(run.started());
    }

    @Test void simpleConversationDoesNotRequireASecondModelCall()
    {
        String q = "你好";
        var policy = choose(q, Length.AUTO);
        var run = new AiToolRun(plan(q), () -> {});
        var client = mock(ChatClient.class);
        assertFalse(policy.checkBeforeSend(plan(q), run));
        assertEquals("你好！", policy.finish("你好！", plan(q), run, client, () -> {}));
        verifyNoInteractions(client);
    }

    @Test void supportedVerdictSurvivesEvenWhenItUsesStrongWording()
    {
        String q = "只根据下面材料判断：甲比乙多三分，乙比丙多两分，三个人里甲分数最高吗？";
        String answer = "可以断定甲的得分最高。";
        var client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().system(anyString()).user(contains(answer)).call().content()).thenReturn("KEEP");
        String result = choose(q, Length.AUTO).finish(answer, plan(q), new AiToolRun(plan(q), () -> {}), client, () -> {});
        assertEquals(answer, result);
    }
}
