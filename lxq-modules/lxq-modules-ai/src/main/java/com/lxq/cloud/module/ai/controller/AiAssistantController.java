package com.lxq.cloud.module.ai.controller;

import com.lxq.cloud.module.ai.dto.AgentActionView;
import com.lxq.cloud.module.ai.dto.AgentConfirmationRequest;
import com.lxq.cloud.module.ai.dto.AiGenerationView;
import com.lxq.cloud.module.ai.dto.ChatRequest;
import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.service.AiAgentActionService;
import com.lxq.cloud.module.ai.service.AiConversationService;
import com.lxq.cloud.module.ai.service.AiGenerationService;
import com.lxq.cloud.module.ai.service.AiGenerationWorker;
import com.lxq.cloud.module.ai.service.AiMessageService;
import com.lxq.cloud.module.ai.service.AiSessionService;
import com.lxq.cloud.module.ai.service.IAiChatService;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 云门户 AI 助手独立 API 组。
 *
 * <p>与简历、邮件等业务接口解耦；旧 /chat 路径仅作为兼容层保留。</p>
 */
@RestController
@RequestMapping("/assistant/v1")
@RequiresLogin
@RequiredArgsConstructor
@Tag(name = "云门户 AI 助手 v1", description = "独立会话、SSE 流式回答与两阶段 Agent 操作")
public class AiAssistantController
{
    private final IAiChatService chatService;
    private final AiSessionService sessionService;
    private final AiMessageService messageService;
    private final AiAgentActionService actionService;
    private final AiConversationService conversationService;
    private final AiGenerationService generations;
    private final AiGenerationWorker worker;

    public record AnswerFeedback(String reason, String detail) {}

    @PutMapping("/messages/{messageId}/feedback")
    @Operation(summary = "评价本人的助手回答")
    public R<Void> feedback(@PathVariable Long messageId, @RequestBody AnswerFeedback input)
    {
        String note = input.detail() == null ? "" : input.detail().trim();
        if (input.reason() == null || !java.util.Set.of("信息不准确", "遗漏了内容", "没回答问题", "其他").contains(input.reason())
                || note.length() > 500)
        {
            return R.fail("请选择反馈原因，说明限500字");
        }
        if (!messageService.saveFeedback(SecurityUtils.getUserId(), messageId, input.reason(), note))
        {
            return R.fail("这条回答已不可用");
        }
        return R.ok();
    }

    @PostMapping("/generations")
    @Operation(summary = "提交可恢复的 AI 生成任务")
    public R<AiGenerationView> generate(@RequestBody ChatRequest request)
    {
        try
        {
            return R.ok(generations.submit(SecurityUtils.getUserId(), SecurityUtils.getUsername(), request));
        }
        catch (ServiceException error)
        {
            return R.fail(error.getCode() == null ? 400 : error.getCode(), error.getMessage());
        }
    }

    @GetMapping("/generations/{id}")
    @Operation(summary = "读取本人生成任务和已保存内容")
    public R<AiGenerationView> generation(@PathVariable Long id)
    {
        return R.ok(generations.get(SecurityUtils.getUserId(), id));
    }

    @GetMapping("/generations/by-request/{requestId}")
    @Operation(summary = "通过幂等键恢复已提交的任务")
    public R<AiGenerationView> generationByRequest(@PathVariable String requestId)
    {
        return R.ok(generations.byRequest(SecurityUtils.getUserId(), requestId));
    }

    @GetMapping("/sessions/{id}/generations")
    @Operation(summary = "读取本人会话的消息与生成状态快照")
    public R<AiGenerationService.ConversationState> generationState(@PathVariable Long id)
    {
        return R.ok(generations.state(SecurityUtils.getUserId(), id));
    }

    @PostMapping("/generations/{id}/cancel")
    @Operation(summary = "停止本人生成任务")
    public R<AiGenerationView> cancelGeneration(@PathVariable Long id)
    {
        AiGenerationView result = generations.cancel(SecurityUtils.getUserId(), id);
        if ("canceled".equals(result.status())) worker.interrupt(id);
        return R.ok(result);
    }

    @PostMapping("/generations/{id}/retry")
    @Operation(summary = "使用同一任务和消息重试生成")
    public R<AiGenerationView> retryGeneration(@PathVariable Long id, @RequestBody RetryGeneration request)
    {
        if (request.version() == null || request.version() < 0) return R.fail(400, "生成版本不合法");
        try
        {
            return R.ok(generations.retry(SecurityUtils.getUserId(), id, request.version()));
        }
        catch (ServiceException error)
        {
            return R.fail(error.getCode() == null ? 400 : error.getCode(), error.getMessage());
        }
    }

    public record RetryGeneration(Long version)
    {
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "发起 SSE 流式对话")
    public SseEmitter stream(@RequestBody ChatRequest request)
    {
        return chatService.chat(SecurityUtils.getUserId(), SecurityUtils.getUsername(), SecurityUtils.isAdmin(), request);
    }

    @GetMapping("/sessions")
    @Operation(summary = "查询当前用户的历史会话")
    public R<?> sessions()
    {
        return R.ok(sessionService.listByUser(SecurityUtils.getUserId()));
    }

    @PostMapping("/sessions")
    @Log(title = "AI会话", businessType = BusinessType.INSERT)
    @Operation(summary = "新建会话")
    public R<AiSession> createSession(@RequestBody(required = false) Map<String, String> body)
    {
        String name = body == null ? "新会话" : body.getOrDefault("name", "新会话");
        if (name == null || name.isBlank()) name = "新会话";
        name = name.trim();
        if (name.length() > 20) throw new ServiceException("会话名称不能超过20个字符");
        return R.ok(sessionService.create(SecurityUtils.getUserId(), name));
    }

    @PutMapping("/sessions/{id}")
    @Log(title = "AI会话", businessType = BusinessType.UPDATE)
    @Operation(summary = "重命名自己的会话")
    public R<?> rename(@PathVariable Long id, @RequestBody Map<String, String> body)
    {
        sessionService.rename(SecurityUtils.getUserId(), id, body.get("name"));
        return R.ok();
    }

    @DeleteMapping("/sessions/{id}")
    @Log(title = "AI会话", businessType = BusinessType.DELETE)
    @Operation(summary = "从自己的会话列表中删除会话")
    public R<?> delete(@PathVariable Long id)
    {
        conversationService.delete(SecurityUtils.getUserId(), id);
        return R.ok();
    }

    @GetMapping("/sessions/{id}/messages")
    @Operation(summary = "查询自己的会话消息")
    public R<?> messages(@PathVariable Long id)
    {
        sessionService.getOwned(SecurityUtils.getUserId(), id);
        return R.ok(messageService.listBySession(id));
    }

    @GetMapping("/sessions/{id}/pending-action")
    @Operation(summary = "查询会话中尚未确认的 Agent 操作")
    public R<AgentActionView> pendingAction(@PathVariable Long id)
    {
        sessionService.getOwned(SecurityUtils.getUserId(), id);
        return R.ok(actionService.latestPendingView(SecurityUtils.getUserId(), id).orElse(null));
    }

    @GetMapping("/sessions/{id}/actions")
    @Operation(summary = "查询会话内全部 Agent 操作（含历史终态，供回放确认卡片）")
    public R<?> actions(@PathVariable Long id)
    {
        sessionService.getOwned(SecurityUtils.getUserId(), id);
        return R.ok(actionService.listSessionViews(SecurityUtils.getUserId(), id));
    }

    @GetMapping("/actions/{token}")
    @Operation(summary = "读取自己发起的 Agent 操作预览")
    public R<AgentActionView> action(@PathVariable String token)
    {
        return R.ok(actionService.view(SecurityUtils.getUserId(), token));
    }

    @PostMapping("/actions/{token}/confirm")
    @Operation(summary = "明确确认并执行 Agent 操作")
    public R<AgentActionView> confirm(@PathVariable String token,
                                      @RequestBody AgentConfirmationRequest request)
    {
        return R.ok(actionService.confirm(SecurityUtils.getUserId(), SecurityUtils.getUsername(), SecurityUtils.isAdmin(), token,
                request, "BUTTON"));
    }

    @PostMapping("/actions/{token}/cancel")
    @Operation(summary = "取消 Agent 操作，不写入业务数据")
    public R<AgentActionView> cancel(@PathVariable String token)
    {
        return R.ok(actionService.cancel(SecurityUtils.getUserId(), token, "BUTTON"));
    }
}
