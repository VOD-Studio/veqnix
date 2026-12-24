package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.entity.AiGenerationJob;
import com.lxq.cloud.module.ai.entity.AiMessage;
import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.mapper.AiGenerationJobMapper;
import com.lxq.cloud.module.ai.mapper.AiMessageMapper;
import com.lxq.cloud.module.ai.service.impl.AiChatServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiGenerationWorkerTest
{
    @Test
    void streamingAvoidsReadingTheLeaseBeforeEveryGuardedWrite()
    {
        AiGenerationJobMapper jobs = mock(AiGenerationJobMapper.class);
        AiChatServiceImpl chat = mock(AiChatServiceImpl.class);
        when(jobs.isRunning(1L, 1)).thenReturn(1);
        when(jobs.append(eq(1L), eq(1), eq("片段"), isNull(), isNull(), isNull())).thenReturn(1);

        when(chat.generate(eq(7L), eq("test"), anyBoolean(), any(), eq(2L), any(), any())).thenAnswer(call -> {
            AiGenerationOutput output = call.getArgument(6);
            output.checkActive();
            for (int index = 0; index < 1_000; index++)
            {
                output.checkStreamingActive();
                output.content("片段");
            }
            output.checkActive();
            return 12;
        });

        worker(jobs, chat).dispatch();

        verify(jobs, atMost(10)).isRunning(1L, 1);
        verify(jobs).complete(1L, 1, 12);
    }

    @Test
    void guardedWritesAndSideEffectsStopImmediatelyWhenTheLeaseIsLost()
    {
        AiGenerationJobMapper jobs = mock(AiGenerationJobMapper.class);
        AiChatServiceImpl chat = mock(AiChatServiceImpl.class);
        when(jobs.isRunning(1L, 1)).thenReturn(1, 0);

        when(chat.generate(eq(7L), eq("test"), anyBoolean(), any(), eq(2L), any(), any())).thenAnswer(call -> {
            AiGenerationOutput output = call.getArgument(6);
            output.checkActive();
            assertThrows(CancellationException.class, () -> output.content("停止后的片段"));
            output.checkActive();
            return 12;
        });

        worker(jobs, chat).dispatch();

        verify(jobs, times(2)).isRunning(1L, 1);
        verify(jobs, never()).complete(1L, 1, 12);
    }

    @Test
    void streamingWithoutWritesRechecksTheLease()
    {
        AiGenerationJobMapper jobs = mock(AiGenerationJobMapper.class);
        AiChatServiceImpl chat = mock(AiChatServiceImpl.class);
        when(jobs.isRunning(1L, 1)).thenReturn(1, 0);

        when(chat.generate(eq(7L), eq("test"), anyBoolean(), any(), eq(2L), any(), any())).thenAnswer(call -> {
            AiGenerationOutput output = call.getArgument(6);
            output.checkActive();
            Thread.sleep(275);
            output.checkStreamingActive();
            return 12;
        });

        worker(jobs, chat).dispatch();

        verify(jobs, times(2)).isRunning(1L, 1);
        verify(jobs, never()).complete(1L, 1, 12);
    }

    private static AiGenerationWorker worker(AiGenerationJobMapper jobs, AiChatServiceImpl chat)
    {
        AiGenerationJob job = new AiGenerationJob();
        job.setId(1L);
        job.setUserMessageId(2L);
        job.setSessionId(3L);
        job.setUserId(7L);
        job.setUsername("test");
        job.setAttempt(1);
        when(jobs.pending(8)).thenReturn(List.of(job));
        when(jobs.claim(1L, 1, 300)).thenReturn(1);

        AiMessageMapper messages = mock(AiMessageMapper.class);
        AiMessage question = new AiMessage();
        question.setId(2L);
        question.setContent("test");
        when(messages.selectById(2L)).thenReturn(question);

        AiSessionService sessions = mock(AiSessionService.class);
        when(sessions.getOwned(7L, 3L)).thenReturn(new AiSession());

        ThreadPoolTaskExecutor executor = mock(ThreadPoolTaskExecutor.class);
        when(executor.getMaxPoolSize()).thenReturn(8);
        doAnswer(call -> {
            Runnable task = call.getArgument(0);
            task.run();
            return null;
        }).when(executor).execute(any(Runnable.class));
        return new AiGenerationWorker(jobs, messages, sessions, chat, new ObjectMapper(), executor, 300);
    }
}
