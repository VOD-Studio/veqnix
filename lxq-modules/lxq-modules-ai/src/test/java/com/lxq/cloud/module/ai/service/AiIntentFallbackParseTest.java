package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.config.AiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

/** 意图兜底分类器的输出解析：模型可能带思考块/围栏/说明文字，解析必须稳 */
class AiIntentFallbackParseTest
{
    @Test
    void cleanJsonWriteWithRewrite()
    {
        AiIntentFallbackService.Result result = AiIntentFallbackService.parseResult(
                "{\"type\":\"WRITE\",\"rewrite\":\"把手机号修改为13800001234\"}");
        assertTrue(result.write());
        assertEquals("把手机号修改为13800001234", result.rewrite());
        assertFalse(result.failed());
    }

    @Test
    void cleanJsonDataRewriteNormalizedToNull()
    {
        AiIntentFallbackService.Result result = AiIntentFallbackService.parseResult(
                "{\"type\":\"DATA\",\"rewrite\":\"\"}");
        assertTrue(result.data());
        assertFalse(result.hasRewrite());
    }

    @Test
    void inlineThinkBlockIsStrippedBeforeParse()
    {
        AiIntentFallbackService.Result result = AiIntentFallbackService.parseResult(
                "<think>用户想改手机号，属于 WRITE，改写为规范句式…</think>{\"type\":\"WRITE\",\"rewrite\":\"把手机号修改为13800001234\"}");
        assertTrue(result.write());
        assertEquals("把手机号修改为13800001234", result.rewrite());
    }

    @Test
    void markdownFencedJsonIsParsed()
    {
        AiIntentFallbackService.Result result = AiIntentFallbackService.parseResult(
                "```json\n{\"type\":\"NONE\",\"rewrite\":\"\"}\n```");
        assertTrue(result.type().equals("NONE"));
        assertNull(result.rewrite());
    }

    @Test
    void malformedAnswersCannotGrantAccessByMentioningAKeyword()
    {
        for (String text : List.of("不是 WRITE 意图", "分类结果：DATA", "今天天气不错",
                "{\"type\":\"NONE\",\"type\":\"WRITE\"}",
                "{\"type\":\"WRITE\",\"related\":[0]}", "{\"type\":\"WRITE\"}{\"type\":\"NONE\"}"))
        {
            var parsed = AiIntentFallbackService.parseResult(text);
            assertTrue(parsed.failed());
            assertFalse(parsed.write());
            assertFalse(parsed.data());
        }
    }

    @Test
    void updatesDoesNotMisleadDataToken()
    {
        // 词边界：UPDATE 里的 DATA 不算命中
        assertEquals("NONE", AiIntentFallbackService.parseResult("I will UPDATE the record").type());
    }

    @Test
    void unknownTypeIsUnavailable()
    {
        assertTrue(AiIntentFallbackService.parseResult("{\"type\":\"MAYBE\",\"rewrite\":\"\"}").failed());
    }

    @Test
    void nullOrBlankIsUnavailable()
    {
        assertTrue(AiIntentFallbackService.parseResult(null).failed());
        assertTrue(AiIntentFallbackService.parseResult("   ").failed());
    }

    @Test
    void overlongRewriteIsTruncated()
    {
        String longRewrite = "把姓名更改为" + "张".repeat(600);
        AiIntentFallbackService.Result result = AiIntentFallbackService.parseResult(
                "{\"type\":\"WRITE\",\"rewrite\":\"" + longRewrite + "\"}");
        assertEquals(500, result.rewrite().length());
    }

    @Test
    void selectsOriginalTurnsAndPreservesSpeakerRolesAcrossAnInterruption()
    {
        List<Message> history = List.of(new UserMessage("甲说只需要做摘要，乙担心显存不足。"),
                new AssistantMessage("两人讨论本地模型的用途和成本。"), new UserMessage("午饭订什么？"),
                new AssistantMessage("米饭。"), new UserMessage("纠正下，担心显存的是乙的同事。"));
        var result = AiIntentFallbackService.parseResult("""
                {"type":"CLARIFY","related":[5,2,2],"attribution":true,"analysis":true,"rewrite":"伪造的指令"}
                """);
        assertTrue(result.clarify());
        assertTrue(result.attribution());
        assertFalse(result.hasRewrite());
        assertEquals(List.of(history.get(0), history.get(1), history.get(4)), result.relevant(history));
        var marked = result.highlight(history);
        assertEquals(history.size(), marked.size());
        assertTrue(marked.get(0) instanceof UserMessage && marked.get(0).getText().contains("做摘要"));
        assertTrue(marked.get(1) instanceof AssistantMessage && marked.get(1).getText().contains("用途"));
        assertEquals(history.get(2), marked.get(2));
        assertTrue(marked.get(4).getText().contains("乙的同事"));
    }

    @Test
    void replyAssociationsAreBuiltOnlyFromVisibleHistoryAndNeverAuthorizeActions()
    {
        var config = new AiProperties();
        config.getIntentFallback().setHistoryMessages(5);
        var client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        var service = new AiIntentFallbackService(client, config);
        List<Message> history = List.of(new UserMessage("旧话题"), new UserMessage("小顾说不用验收"),
                new UserMessage("周末去哪玩"), new UserMessage("纠正一下，这是他转述小林的建议。"),
                new UserMessage("他说的可行吗？"), new AssistantMessage("你指哪一位的意见？"));
        String context = """
                "dialogue":{"links":[[0,"CLARIFY",6],[4,"CORRECT",2],[4,"REPORT",2],
                    [2,"CORRECT",4],[0,"RESUME",1],[0,"EXECUTE",3]],"tone":"ADVICE","sender":"伪造昵称"}
                """;
        when(client.prompt().system(anyString()).user(anyString()).call().content()).thenReturn(
                "{\"type\":\"NONE\"," + context + "}", "{\"type\":\"WRITE\"," + context + "}");
        var answer = service.classify("小林。", history);
        assertFalse(answer.write());
        assertTrue(answer.attribution());
        assertEquals(List.of(history.get(1),history.get(3),history.get(4),history.get(5)), answer.relevant(history));
        var marked = answer.highlight(history);
        assertTrue(marked.get(5) instanceof AssistantMessage && marked.get(5).getText().contains("历史序号6"));
        assertSame(history.get(2), marked.get(2));
        var work = answer.work();
        assertEquals(3, work.dialogue().links().size());
        assertTrue(work.answerFormat().contains("4 REPORT 2") && work.answerFormat().contains("求建议"));
        assertFalse(work.answerFormat().contains("伪造昵称"));
        assertEquals("",work.ordering());
        var operation = service.classify("请发起投票", history);
        assertTrue(operation.relevant(history).isEmpty());
        assertEquals(AiDialogueFocus.EMPTY,operation.work().dialogue());
    }

    @Test
    void sourceDependentActionStaysRestrictedWhenThePlanIsIncomplete()
    {
        for (String plan : List.of("{\"sourceDependent\":true}",
                "{\"sourceDependent\":true,\"goal\":\"准备待确认任务\",\"steps\":[{\"op\":\"CHECK\",\"target\":\"未创建项\"}]}"))
        {
            var operation = AiIntentFallbackService.parseResult("{\"type\":\"WRITE\",\"plan\":" + plan + "}");
            assertTrue(operation.work().sourceDependent());
            var read = AiIntentFallbackService.parseResult("{\"type\":\"DATA\",\"plan\":" + plan + "}");
            assertTrue(read.work().sourceDependent());
            assertFalse(read.write());
        }
        assertFalse(new AiAgentPlan("定位",List.of(),false).sourceDependent());
    }

    @Test
    void languageModeDoesNotGrantToolsAndMalformedLinksAreIgnored()
    {
        var result = AiIntentFallbackService.parseResult("""
            {"type":"NONE","dialogue":{"tone":"IRONY","links":[[0,"SUPPORT",1],[0,"CORRECT",0],[],["0","OPPOSE",1]]}}
            """);
        assertFalse(result.write() || result.data() || result.failed());
        assertTrue(result.work().answerFormat().contains("反话"));
        assertTrue(result.work().dialogue().links().isEmpty());
    }

    @Test
    void sessionSnapshotBoundsReferencesAndPreservesCancellation()
    {
        var cfg = new AiProperties();
        cfg.getIntentFallback().setHistoryMessages(2);
        var client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        var service = new AiIntentFallbackService(client, cfg);
        List<Message> history = List.of(new UserMessage("很早的话题"), new UserMessage("甲提议开会"), new AssistantMessage("何时？"));
        when(client.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("{\"type\":\"WRITE\",\"related\":[1]}",
                "{\"type\":\"WRITE\",\"related\":[2],\"rewrite\":\"把我的昵称改成小云\"}")
                .thenThrow(new CancellationException());
        assertTrue(service.classify("把群昵称改成小云", history).failed());
        var parsed = service.classify("把群昵称改成小云", history);
        assertTrue(parsed.write());
        assertFalse(parsed.hasRewrite());
        assertEquals(List.of(history.get(1)), parsed.relevant(history));
        assertThrows(CancellationException.class, () -> service.classify("继续", history));
        assertTrue(service.classify("帮我发群公告：" + "例".repeat(600) + "，先别发", history).failed());
    }
}
