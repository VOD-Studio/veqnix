package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.dto.AgentActionView;
import com.lxq.cloud.module.ai.dto.AiGenerationView;
import com.lxq.cloud.module.ai.dto.ChatRequest;
import com.lxq.cloud.module.ai.entity.AiGenerationJob;
import com.lxq.cloud.module.ai.entity.AiMessage;
import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.mapper.AiGenerationJobMapper;
import com.lxq.cloud.module.ai.mapper.AiMessageMapper;
import com.lxq.cloud.module.ai.service.impl.AiChatServiceImpl;
import com.lxq.common.core.exception.ServiceException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class AiGenerationService
{
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final AiGenerationJobMapper jobs;
    private final AiMessageMapper messages;
    private final AiMessageService messageService;
    private final AiSessionService sessions;
    private final AiAgentActionService actions;
    private final AiChatServiceImpl chat;
    private final AiAttachmentService attachments;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;

    public AiGenerationService(AiGenerationJobMapper jobs, AiMessageMapper messages,
                               AiMessageService messageService, AiSessionService sessions,
                               AiAgentActionService actions, AiChatServiceImpl chat,
                               AiAttachmentService attachments, ObjectMapper json,
                               @Qualifier("aiTransactionManager") PlatformTransactionManager manager)
    {
        this.jobs = jobs;
        this.messages = messages;
        this.messageService = messageService;
        this.sessions = sessions;
        this.actions = actions;
        this.chat = chat;
        this.attachments = attachments;
        this.json = json;
        this.transaction = new TransactionTemplate(manager);
    }

    public AiGenerationView submit(Long userId, String username, ChatRequest request)
    {
        String requestId = requireRequestId(request.getClientRequestId());
        AiGenerationJob existing = jobs.byRequest(userId, requestId);
        String hash = fingerprint(request);
        if (existing != null)
        {
            return replay(userId, existing, hash);
        }
        AiChatServiceImpl.PreparedChat prepared = chat.prepare(request);
        if (prepared.datasource() != null && prepared.datasource().length() > 128)
        {
            throw new ServiceException("数据源名称过长");
        }
        try
        {
            return transaction.execute(ignored -> {
                Long sessionId = request.getSessionId();
                AiSession session = sessionId == null
                        ? sessions.create(userId, prepared.question())
                        : sessions.getOwnedForUpdate(userId, sessionId);
                AiGenerationJob duplicate = jobs.byRequest(userId, requestId);
                if (duplicate != null)
                {
                    // 新会话竞争时回滚本事务创建的会话，再在事务外返回原任务。
                    throw new DuplicateKeyException("AI clientRequestId already exists");
                }
                requireAvailable(session.getId());
                AiMessage question = newMessage(session.getId(), userId, "user", prepared.question());
                question.setAttachments(attachments.toJson(prepared.attachments()));
                messageService.save(question);
                AiMessage answer = newMessage(session.getId(), userId, "assistant", "");
                messageService.save(answer);
                AiGenerationJob job = new AiGenerationJob();
                job.setUserId(userId);
                job.setSessionId(session.getId());
                job.setUserMessageId(question.getId());
                job.setMessageId(answer.getId());
                job.setClientRequestId(requestId);
                job.setRequestHash(hash);
                job.setUsername(username);
                job.setDatasource(prepared.datasource());
                job.setStatus("pending");
                job.setAttempt(1);
                jobs.insert(job);
                sessions.increaseMessageCount(session.getId(), 2);
                return AiGenerationView.of(job, session, answer, false);
            });
        }
        catch (DuplicateKeyException error)
        {
            AiGenerationJob winner = jobs.byRequest(userId, requestId);
            if (winner == null) throw error;
            return replay(userId, winner, hash);
        }
    }

    @Transactional(value = "aiTransactionManager", readOnly = true)
    public AiGenerationView get(Long userId, Long id)
    {
        AiGenerationJob job = ownedJob(userId, jobs.selectById(id));
        return view(job, sessions.getOwned(userId, job.getSessionId()), true);
    }

    @Transactional(value = "aiTransactionManager", readOnly = true)
    public AiGenerationView byRequest(Long userId, String requestId)
    {
        AiGenerationJob job = jobs.byRequest(userId, requireRequestId(requestId));
        return job == null ? null : view(job, sessions.getOwned(userId, job.getSessionId()), false);
    }

    @Transactional(value = "aiTransactionManager", isolation = Isolation.REPEATABLE_READ)
    public ConversationState state(Long userId, Long sessionId)
    {
        AiSession session = sessions.getOwned(userId, sessionId);
        List<AiMessage> history = messageService.listBySession(sessionId);
        Map<Long, AiMessage> byId = history.stream().collect(Collectors.toMap(AiMessage::getId, Function.identity()));
        List<AiGenerationView> generations = jobs.bySession(sessionId).stream()
                .map(job -> AiGenerationView.of(job, session, byId.get(job.getMessageId()), false))
                .toList();
        return new ConversationState(history, generations, actions.listSessionViews(userId, sessionId));
    }

    @Transactional("aiTransactionManager")
    public AiGenerationView cancel(Long userId, Long id)
    {
        AiGenerationJob job = ownedJob(userId, jobs.selectById(id));
        AiSession session = sessions.getOwnedForUpdate(userId, job.getSessionId());
        jobs.cancel(id);
        return view(jobs.byIdForUpdate(id), session, false);
    }

    @Transactional(value = "aiTransactionManager", isolation = Isolation.READ_COMMITTED)
    public AiGenerationView retry(Long userId, Long id, long version)
    {
        AiGenerationJob job = ownedJob(userId, jobs.selectById(id));
        AiSession session = sessions.getOwnedForUpdate(userId, job.getSessionId());
        job = jobs.byIdForUpdate(id);
        if ("failed".equals(job.getStatus()) && job.getVersion() == version)
        {
            requireAvailable(job.getSessionId());
            jobs.retry(id, version);
        }
        return view(jobs.byIdForUpdate(id), session, false);
    }

    private void requireAvailable(Long sessionId)
    {
        if (jobs.countActive(sessionId) > 0)
        {
            throw new ServiceException("该会话正在生成，请等待完成或点击停止", 409);
        }
    }

    private AiGenerationView replay(Long userId, AiGenerationJob job, String hash)
    {
        if (!job.getRequestHash().equals(hash))
        {
            throw new ServiceException("请求标识已用于其他消息", 409);
        }
        return view(job, sessions.getOwned(userId, job.getSessionId()), false);
    }

    private AiGenerationView view(AiGenerationJob job, AiSession session, boolean includeContent)
    {
        return AiGenerationView.of(job, session, messages.selectById(job.getMessageId()), includeContent);
    }

    private static AiGenerationJob ownedJob(Long userId, AiGenerationJob job)
    {
        if (job == null || !userId.equals(job.getUserId())) throw new ServiceException("生成任务不存在");
        return job;
    }

    private static AiMessage newMessage(Long sessionId, Long userId, String role, String content)
    {
        AiMessage message = new AiMessage();
        message.setSessionId(sessionId);
        message.setUserId(userId);
        message.setRole(role);
        message.setContent(content);
        message.setTokenUsage(0);
        return message;
    }

    private static String requireRequestId(String requestId)
    {
        if (requestId == null || !REQUEST_ID.matcher(requestId).matches())
        {
            throw new ServiceException("请求标识不合法");
        }
        return requestId;
    }

    private String fingerprint(ChatRequest request)
    {
        try
        {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(request)));
        }
        catch (JsonProcessingException | NoSuchAlgorithmException error)
        {
            throw new IllegalStateException("无法计算对话请求摘要", error);
        }
    }

    public record ConversationState(List<AiMessage> messages, List<AiGenerationView> generations,
                                    List<AgentActionView> actions)
    {
    }
}
