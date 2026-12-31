package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.config.AiProperties;
import com.lxq.cloud.module.ai.entity.AiMessage;
import com.lxq.cloud.module.ai.entity.AiSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiContextCompressorTest
{
    private final ChatClient model = mock(ChatClient.class);
    private final ThreadPoolTaskExecutor executor = mock(ThreadPoolTaskExecutor.class);
    private final AiContextCompressor compressor = new AiContextCompressor(model, executor);
    private final AiMessageService messages = mock(AiMessageService.class);
    private final AiSessionService sessions = mock(AiSessionService.class);
    private final AiAttachmentService attachments = mock(AiAttachmentService.class);
    private final AiProperties.Kimi settings = new AiProperties.Kimi();
    private final AiSession session = new AiSession();

    @BeforeEach
    void setup()
    {
        settings.setContextWindow(2);
        settings.setSummaryThreshold(4);
        session.setId(5L);
        session.setUserId(3L);
        session.setDelFlag("0");
        session.setMessageCount(6);
        when(sessions.getById(5L)).thenReturn(session);
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(executor).execute(any(Runnable.class));
    }

    @Test
    void advancesByBatchAndReadsSummaryOnlyBeforeCurrentTurn()
    {
        var request = mock(ChatClient.ChatClientRequestSpec.class, RETURNS_SELF);
        var response = mock(ChatClient.CallResponseSpec.class);
        when(model.prompt()).thenReturn(request);
        when(request.call()).thenReturn(response);
        when(response.content()).thenReturn("<think>隐含信息</think>保留预算", "预算改为 300");
        var first = List.of(message(1, "上限 500"), message(2, "已了解"),
                message(3, "改为 300"), message(4, "收到修改"));
        when(messages.contextBatch(5L, 0L, 4)).thenReturn(first);
        when(messages.contextBatch(5L, 2L, 4)).thenReturn(List.of(first.get(2), first.get(3),
                message(5, "接着说"), message(6, "细节")));
        doAnswer(call -> {
            session.setContextSummary(call.getArgument(1));
            return null;
        }).when(sessions).updateSummary(eq(session), anyString());
        compressor.refresh(session, messages, sessions, settings);
        when(messages.recentContext(5L, 4, 5L)).thenReturn(first);
        List<Message> history = compressor.history(session, 5L, messages, attachments, settings);
        assertEquals(3, history.size());
        assertInstanceOf(UserMessage.class, history.get(0));
        assertTrue(history.get(0).getText().contains("保留预算"));
        assertFalse(history.get(0).getText().contains("隐含信息"));
        assertEquals("改为 300", history.get(1).getText());

        compressor.refresh(session, messages, sessions, settings);
        compressor.refresh(session, messages, sessions, settings);
        var prompts = ArgumentCaptor.forClass(String.class);
        verify(request, times(2)).user(prompts.capture());
        String second = prompts.getAllValues().get(1);
        assertTrue(second.contains("保留预算") && second.contains("改为 300"));
        assertFalse(second.contains("上限 500") || second.contains("接着说"));
        verify(messages).contextBatch(5L, 4L, 4);

        // 重试比摘要早的消息，不得把当时还未出现的更正带回。
        when(messages.recentContext(5L, 4, 3L)).thenReturn(first.subList(0, 2));
        var retry = compressor.history(session, 3L, messages, attachments, settings);
        assertEquals(2, retry.size());
        assertEquals("上限 500", retry.get(0).getText());
    }

    @Test
    void bridgesUncompressedHistoryAndRejectsForeignLegacyAndBillingData()
    {
        session.setContextSummary("旧格式摘要无截止时间");
        var foreign = message(4, "别人的会话");
        foreign.setUserId(81L);
        var current = message(7, "本轮提问");
        when(messages.recentContext(5L, 4, 7L)).thenReturn(List.of(
                message(1, "不要超过预算"), message(2, "【模型用量与余额】账单详情"), foreign, current));
        var history = compressor.history(session, 7L, messages, attachments, settings);
        assertEquals(1, history.size());
        String text = history.get(0).getText();
        assertTrue(text.contains("不要超过预算"));
        assertFalse(text.contains("旧格式") || text.contains("账单") || text.contains("别人") || text.contains("本轮"));
        assertTrue(compressor.history(session, null, messages, attachments, settings).isEmpty());
        verifyNoInteractions(model);
    }

    @Test
    void failedSummaryNeverAdvancesTheCursor()
    {
        when(model.prompt()).thenThrow(new IllegalStateException());
        when(messages.contextBatch(5L, 0L, 4)).thenReturn(List.of(
                message(1, "目标"), message(2, "收到"), message(3, "要求"), message(4, "结论")));
        compressor.refresh(session, messages, sessions, settings);
        verify(sessions, never()).updateSummary(any(), anyString());
    }

    @Test
    void privateCommandsAndRedirectedGroupWritesDoNotBecomeFutureTopicEvidence()
    {
        when(messages.recentContext(5L, 4, 7L)).thenReturn(List.of(
                message(1, "记住群规：禁止发广告"), message(2, "请在目标群里告诉机器人。这里没有修改群记忆。"),
                message(3, "记住我的项目代号叫星桥"), message(4, "记住了，项目代号为星桥。")));
        assertTrue(compressor.history(session, 7L, messages, attachments, settings).isEmpty());
    }

    private AiMessage message(long id, String content)
    {
        AiMessage message = new AiMessage();
        message.setId(id);
        message.setSessionId(session.getId());
        message.setUserId(session.getUserId());
        message.setRole(id % 2 == 1 ? "user" : "assistant");
        message.setContent(content);
        return message;
    }
}
