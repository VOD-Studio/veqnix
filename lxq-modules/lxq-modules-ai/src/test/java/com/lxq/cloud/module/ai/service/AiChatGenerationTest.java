package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.dto.AgentActionView;
import com.lxq.cloud.module.ai.entity.AiAgentAction;
import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.knowledge.service.KnowledgeSearchService;
import com.lxq.cloud.module.ai.knowledge.tool.KnowledgeSearchTool;
import com.lxq.cloud.module.ai.service.impl.AiChatServiceImpl;
import com.lxq.cloud.module.ai.tool.DatabaseQueryTool;
import com.lxq.cloud.module.ai.tool.MusicReadTools;
import com.lxq.cloud.module.ai.tool.PortalReadTools;
import com.lxq.cloud.module.ai.tool.PortalWriteTools;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AiChatGenerationTest
{
    private final ChatClient model = mock(ChatClient.class);
    private final ChatClient.StreamResponseSpec stream = mock(ChatClient.StreamResponseSpec.class);
    private final AiSensitiveWordService sensitive = mock(AiSensitiveWordService.class);
    private final AiAgentActionService actions = mock(AiAgentActionService.class);
    private final AiGenerationOutput output = mock(AiGenerationOutput.class);
    private final AiSession session = new AiSession();
    private AiChatServiceImpl chat;
    private final AiUsageService usage = mock(AiUsageService.class);
    private final AiProperties properties = new AiProperties();
    private final AiIntentFallbackService routing = mock(AiIntentFallbackService.class);
    private final AiContextCompressor compressor = mock(AiContextCompressor.class);
    private final AiModelManager modelManager = mock(AiModelManager.class);

    @BeforeEach
    void setUp()
    {
        properties.getIntentFallback().setEnabled(false);
        AiPromptBuilder prompt = mock(AiPromptBuilder.class);
        when(prompt.buildSystemPrompt(null, false, false, false)).thenReturn("系统提示");
        AiMessageService messages = mock(AiMessageService.class);
        when(messages.recentContext(20L, properties.getKimi().getContextWindow(), 30L)).thenReturn(List.of());
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class, RETURNS_SELF);
        when(model.prompt()).thenReturn(request);
        when(request.stream()).thenReturn(stream);
        when(sensitive.filter(anyString())).thenAnswer(call -> call.getArgument(0));
        session.setId(20L);
        chat = new AiChatServiceImpl(model, mock(ChatClient.class), mock(ThreadPoolTaskExecutor.class),
                properties, modelManager, mock(AiAttachmentService.class), prompt,
                mock(AiSessionService.class), messages, sensitive, mock(AiSkillService.class),
                mock(AiUserStatService.class), compressor, mock(DatabaseQueryTool.class),
                actions, mock(PortalReadTools.class), mock(PortalWriteTools.class), mock(MusicReadTools.class),
                mock(KnowledgeSearchService.class), mock(KnowledgeSearchTool.class),
                routing, usage, new ObjectMapper());
    }

    @Test
    void persistsModelChunksAndReasoningSeparately()
    {
        when(stream.chatResponse()).thenReturn(Flux.just(chunk("<thi"), chunk("nk>推理</think>第一段"), chunk("第二段")));

        assertEquals(0, generate("你好"));

        var events = inOrder(output);
        events.verify(output).reasoning("推理");
        events.verify(output).content("第一段");
        events.verify(output).content("第二段");
        events.verify(output).status("回答生成完毕，本轮对话结束。");
    }

    @Test
    void modelCanVetoKeywordWriteAndRequestClarificationWithoutMountingTools()
    {
        properties.getIntentFallback().setEnabled(true);
        when(output.canSelectAction()).thenReturn(true);
        String question = "请把那个群的机器人关掉";
        var snapshot = List.<Message>of(
                new UserMessage("星桥和海风两个群都开了机器人。"),
                new AssistantMessage("两个群分别由不同团队管理。"));
        when(compressor.history(eq(session), eq(30L), any(), any(), any())).thenReturn(snapshot);
        when(routing.classify(question, snapshot)).thenReturn(AiIntentFallbackService.parseResult("""
                {"type":"CLARIFY","related":[1],"attribution":false,"focus":"BOT_SETTINGS"}
                """));
        when(stream.chatResponse()).thenReturn(Flux.just(chunk("要关星桥群，还是海风群？")));
        generate(question);
        verify(output).content("要关星桥群，还是海风群？");
        verifyNoInteractions(modelManager);
        verify(actions, never()).preview(any(), anyString(), eq(false), any(), anyString());
    }

    @Test
    void failedInterpretationDoesNotExecuteApparentWrite()
    {
        properties.getIntentFallback().setEnabled(true);
        when(output.canSelectAction()).thenReturn(true);
        when(routing.classify(anyString(), any())).thenReturn(AiIntentFallbackService.Result.unavailable());
        generate("请把星桥群的机器人关掉");
        verify(output).content(org.mockito.ArgumentMatchers.contains("尚未执行"));
        verifyNoInteractions(model, modelManager);
    }

    @Test
    void groupAgreementInAssistantCannotChangeGroupOrEnterPrivateMemory()
    {
        properties.getIntentFallback().setEnabled(true);
        when(routing.classify(anyString(), any())).thenReturn(AiIntentFallbackService.parseResult("""
                {"type":"GROUP_MEMORY"}
                """));
        generate("以后这就算星桥群长期的约定，帮我存一下");
        verify(output).content(org.mockito.ArgumentMatchers.contains("没有修改群记忆"));
        verifyNoInteractions(model, modelManager, actions);
    }

    @Test
    void unrecognizedPersonalCommandsCanOnlyRedirectAndMustKeepSecretsLocal()
    {
        properties.getIntentFallback().setEnabled(true);
        var store = mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        ReflectionTestUtils.setField(chat, "personalMemory", new AiPersonalMemoryService(store));
        generate("记住我的密码是演示值");
        verifyNoInteractions(routing);
        String request = "记一下，今天起在星桥群大家一律不得刷屏";
        when(routing.classify(request, List.of())).thenReturn(AiIntentFallbackService.parseResult("""
                {"type":"GROUP_MEMORY"}
                """));
        generate(request);
        verify(output).content(org.mockito.ArgumentMatchers.contains("没有修改群记忆"));
        verifyNoInteractions(model, modelManager, actions, store, compressor);
    }

    @Test
    void blocksCrossChunkSensitiveTextBeforeCallingPersistence()
    {
        when(sensitive.enabledWordsCached()).thenReturn(List.of("禁止拼接"));
        CountDownLatch upstreamCanceled = new CountDownLatch(1);
        when(stream.chatResponse()).thenReturn(Flux.just(chunk("正常前缀禁止"), chunk("拼接后续"))
                .concatWith(Flux.never()).doOnCancel(upstreamCanceled::countDown));
        StringBuilder persisted = new StringBuilder();
        doAnswer(call -> {
            persisted.append(call.<String>getArgument(0));
            return null;
        }).when(output).content(anyString());

        assertEquals(0, generate("你好"));

        assertEquals(0, upstreamCanceled.getCount());
        assertTrue(persisted.toString().startsWith("正常前"));
        assertFalse(persisted.toString().contains("禁止拼接"));
    }

    @Test
    void interruptionOfWorkerClosesModelSubscription()
            throws InterruptedException
    {
        CountDownLatch firstChunk = new CountDownLatch(1);
        CountDownLatch upstreamCanceled = new CountDownLatch(1);
        CountDownLatch workerFinished = new CountDownLatch(1);
        when(stream.chatResponse()).thenReturn(Flux.just(chunk("第一段")).concatWith(Flux.never())
                .doOnCancel(upstreamCanceled::countDown));
        doAnswer(call -> {
            firstChunk.countDown();
            return null;
        }).when(output).content("第一段");
        FutureTask<Integer> worker = new FutureTask<>(() -> {
            try
            {
                return generate("你好");
            }
            finally
            {
                workerFinished.countDown();
            }
        });
        Thread thread = new Thread(worker, "chat-generation-test");
        thread.setDaemon(true);
        thread.start();

        try
        {
            assertTrue(firstChunk.await(5, TimeUnit.SECONDS), "首个分片必须先持久化");
            assertTrue(worker.cancel(true));
            assertTrue(upstreamCanceled.await(5, TimeUnit.SECONDS), "停止任务需要取消模型订阅");
            assertTrue(workerFinished.await(5, TimeUnit.SECONDS), "取消后任务线程应返回");
            verify(output, never()).status("回答生成完毕，本轮对话结束。");
        }
        finally
        {
            worker.cancel(true);
        }
    }

    @Test
    void bindsTextConfirmationBeforeExecutingAction()
    {
        AiAgentAction pending = new AiAgentAction();
        pending.setActionToken("action-1");
        AgentActionView executed = actionView("EXECUTED");
        when(output.canSelectAction()).thenReturn(true);
        when(actions.latestPending(10L, 20L)).thenReturn(Optional.of(pending));
        when(actions.confirm(eq(10L), eq("tester"), eq(false), eq("action-1"), any(), eq("TEXT")))
                .thenReturn(executed);

        generate("确认执行");

        var calls = inOrder(output, actions);
        calls.verify(output).bindAction("action-1");
        calls.verify(actions).confirm(eq(10L), eq("tester"), eq(false), eq("action-1"), any(), eq("TEXT"));
        calls.verify(output).action(executed);
        verifyNoInteractions(model);
    }

    @Test
    void retryOfTextConfirmationReturnsBoundActionWithoutExecutingAgain()
    {
        AgentActionView executed = actionView("EXECUTED");
        when(output.actionToken()).thenReturn("action-1");
        when(actions.view(10L, "action-1")).thenReturn(executed);

        generate("确认执行");

        verify(output).action(executed);
        verify(actions, never()).latestPending(10L, 20L);
        verify(actions, never()).confirm(any(), anyString(), eq(false), anyString(), any(), anyString());
        verifyNoInteractions(model);
    }

    @Test
    void unboundRetryDoesNotChooseAnotherPendingAction()
    {
        when(output.canSelectAction()).thenReturn(false);

        generate("取消操作");

        verify(output).content("无法从本轮记录确定要处理的操作，请在对应的操作卡片上确认或取消。");
        verifyNoInteractions(actions, model);
    }

    @Test
    void billingQuestionsUseTheAuthenticatedRoleAndNeverPromptAnExternalModel()
    {
        String question = "DeepSeek和GPT余额还剩多少？";
        when(usage.answer(question, false)).thenReturn("仅限管理员");
        when(usage.answer(question, true)).thenReturn("【模型用量与余额】余额 5 CNY");
        assertEquals(0, generate(question));
        verify(output).content("仅限管理员");
        assertEquals(0, chat.generate(1L, "admin", true, session, 30L,
                new AiChatServiceImpl.PreparedChat(question, List.of(), null), output));
        verify(output).content("【模型用量与余额】余额 5 CNY");
        verifyNoInteractions(model, actions);
    }

    private int generate(String question)
    {
        return chat.generate(10L, "tester", false, session, 30L,
                new AiChatServiceImpl.PreparedChat(question, List.of(), null), output);
    }

    private ChatResponse chunk(String text)
    {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private AgentActionView actionView(String status)
    {
        AgentActionView action = new AgentActionView();
        action.setActionToken("action-1");
        action.setStatus(status);
        return action;
    }
}
