package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.dto.AgentActionView;
import com.lxq.cloud.module.ai.dto.ChatAttachment;
import com.lxq.cloud.module.ai.entity.AiGenerationJob;
import com.lxq.cloud.module.ai.entity.AiMessage;
import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.mapper.AiGenerationJobMapper;
import com.lxq.cloud.module.ai.mapper.AiMessageMapper;
import com.lxq.cloud.module.ai.service.impl.AiChatServiceImpl;
import com.lxq.common.security.utils.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

@Component
public class AiGenerationWorker
{
    private static final Logger log = LoggerFactory.getLogger(AiGenerationWorker.class);
    private static final TypeReference<List<ChatAttachment>> ATTACHMENTS = new TypeReference<>() { };
    private static final long STREAM_CHECK_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(250);

    private final AiGenerationJobMapper jobs;
    private final AiMessageMapper messages;
    private final AiSessionService sessions;
    private final AiChatServiceImpl chat;
    private final ObjectMapper json;
    private final ThreadPoolTaskExecutor executor;
    private final int timeoutSeconds;
    private final Map<Long, RunningTask> running = new ConcurrentHashMap<>();

    public AiGenerationWorker(AiGenerationJobMapper jobs, AiMessageMapper messages, AiSessionService sessions,
                              AiChatServiceImpl chat, ObjectMapper json,
                              @Qualifier("aiGenerationExecutor") ThreadPoolTaskExecutor executor,
                              @Value("${ai.generation.timeout-seconds:300}") int timeoutSeconds)
    {
        this.jobs = jobs;
        this.messages = messages;
        this.sessions = sessions;
        this.chat = chat;
        this.json = json;
        this.executor = executor;
        this.timeoutSeconds = Math.max(1, timeoutSeconds);
    }

    @Scheduled(fixedDelay = 1000)
    public void dispatch()
    {
        int capacity = executor.getMaxPoolSize() - running.size();
        if (capacity <= 0) return;
        for (AiGenerationJob job : jobs.pending(capacity))
        {
            RunningTask task = new RunningTask(job);
            if (running.putIfAbsent(job.getId(), task) != null) continue;
            try
            {
                executor.execute(() -> {
                    try
                    {
                        task.future.run();
                    }
                    finally
                    {
                        running.remove(job.getId(), task);
                    }
                });
            }
            catch (TaskRejectedException error)
            {
                // 保持 pending，空出执行线程后再认领。
                running.remove(job.getId(), task);
            }
        }
    }

    @Scheduled(fixedDelay = 5000)
    public void renewLeases()
    {
        jobs.failExpired();
        running.values().forEach(task -> {
            if (task.generating && jobs.heartbeat(task.job.getId(), task.job.getAttempt()) == 0)
            {
                task.future.cancel(true);
            }
        });
    }

    public void interrupt(Long id)
    {
        RunningTask task = running.get(id);
        if (task != null) task.future.cancel(true);
    }

    private void execute(RunningTask task)
    {
        AiGenerationJob job = task.job;
        Long id = job.getId();
        int attempt = job.getAttempt();
        try
        {
            if (jobs.claim(id, attempt, timeoutSeconds) != 1) return;
            task.generating = true;
            AiSession session = sessions.getOwned(job.getUserId(), job.getSessionId());
            AiMessage question = messages.selectById(job.getUserMessageId());
            List<ChatAttachment> attachments = question.getAttachments() == null ? List.of()
                    : json.readValue(question.getAttachments(), ATTACHMENTS);
            AiChatServiceImpl.PreparedChat prepared = new AiChatServiceImpl.PreparedChat(
                    question.getContent(), attachments, job.getDatasource());
            int tokens = chat.generate(job.getUserId(), job.getUsername(), SecurityUtils.isAdmin(job.getUserId()),
                    session, question.getId(), prepared, new PersistentOutput(job));
            task.generating = false;
            if (jobs.complete(id, attempt, tokens) > 0)
            {
                try
                {
                    chat.recordCompleted(job.getUserId(), session, question.getContent(), tokens);
                }
                catch (Exception error)
                {
                    log.warn("AI 生成已保存，统计或摘要更新失败 jobId={}", id, error);
                }
            }
        }
        catch (CancellationException error)
        {
            // 已取消或过期的任务不能写入；进程正常关闭时由过期检查保留部分结果并标记失败。
        }
        catch (Exception error)
        {
            if (!Thread.currentThread().isInterrupted())
            {
                log.warn("AI 生成失败 jobId={}, errorType={}", id, error.getClass().getSimpleName());
                jobs.fail(id, attempt, "生成暂时失败，请重试。");
            }
        }
        finally
        {
            task.generating = false;
        }
    }

    private final class RunningTask
    {
        private final AiGenerationJob job;
        private final FutureTask<Void> future;
        private volatile boolean generating;

        private RunningTask(AiGenerationJob job)
        {
            this.job = job;
            this.future = new FutureTask<>(() -> execute(this), null);
        }
    }

    private final class PersistentOutput implements AiGenerationOutput
    {
        private final Long id;
        private final int attempt;
        private final List<Map<String, Object>> steps = new ArrayList<>();
        private String actionToken;
        private long lastActiveCheckNanos = System.nanoTime();

        private PersistentOutput(AiGenerationJob job)
        {
            this.id = job.getId();
            this.attempt = job.getAttempt();
            this.actionToken = job.getActionToken();
        }

        @Override
        public void status(String text)
        {
            steps.add(Map.of("seq", steps.size() + 1, "text", text, "ts", System.currentTimeMillis()));
            try
            {
                append(null, null, json.writeValueAsString(steps), null);
            }
            catch (JsonProcessingException error)
            {
                throw new IllegalStateException("无法保存生成步骤", error);
            }
        }

        @Override
        public void reasoning(String chunk)
        {
            append(null, chunk, null, null);
        }

        @Override
        public void content(String chunk)
        {
            append(chunk, null, null, null);
        }

        @Override
        public void action(AgentActionView view)
        {
            bindAction(view.getActionToken());
        }

        @Override
        public String actionToken()
        {
            return actionToken;
        }

        @Override
        public boolean canSelectAction()
        {
            return attempt == 1;
        }

        @Override
        public void bindAction(String token)
        {
            append(null, null, null, token);
            actionToken = token;
        }

        @Override
        public void checkActive()
        {
            if (Thread.currentThread().isInterrupted() || jobs.isRunning(id, attempt) != 1)
            {
                throw new CancellationException();
            }
            lastActiveCheckNanos = System.nanoTime();
        }

        @Override
        public void checkStreamingActive()
        {
            // 每次成功写入已验证任务状态；没有可写输出的模型片段也定期查库。
            if (Thread.currentThread().isInterrupted()
                    || System.nanoTime() - lastActiveCheckNanos >= STREAM_CHECK_INTERVAL_NANOS)
            {
                checkActive();
            }
        }

        private void append(String content, String reasoning, String stepsJson, String actionToken)
        {
            if (Thread.currentThread().isInterrupted() || jobs.append(id, attempt, content, reasoning, stepsJson, actionToken) == 0)
            {
                throw new CancellationException();
            }
            lastActiveCheckNanos = System.nanoTime();
        }
    }
}
