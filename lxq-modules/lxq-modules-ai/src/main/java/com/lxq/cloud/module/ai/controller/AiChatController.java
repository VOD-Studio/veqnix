package com.lxq.cloud.module.ai.controller;

import com.lxq.ai.api.domain.AiChatRequest;
import com.lxq.ai.api.domain.AiChatResult;
import com.lxq.cloud.module.ai.service.AiDirectChatService;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.web.controller.BaseController;
import com.lxq.common.security.annotation.InnerAuth;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 内部直调接口（/ai/chat/inner）。
 *
 * <p>2026-09-09 起门户与后台对话统一走 {@link AiAssistantController}（/ai/assistant/v1/**），
 * 本 Controller 原有的对话/会话/消息端点已删除；仅保留 /inner 供 resume 模块经
 * LocalRemoteAiChatService（bean 直调，非 HTTP）同步调用大模型。</p>
 *
 * @author lxq
 */
@RestController
@RequestMapping("/chat")
public class AiChatController extends BaseController
{
    private final AiDirectChatService directChatService;

    public AiChatController(AiDirectChatService directChatService)
    {
        this.directChatService = directChatService;
    }

    /**
     * 大模型直调（内部接口）：其他模块经 lxq-api-ai 的 RemoteAiChatService 调用，
     * 用"当前启用模型"同步回答一段提示词，无会话落库。
     * 大模型配置/构建/调用全部收敛在本模块，调用方零模型依赖。
     */
    @InnerAuth
    @PostMapping("/inner")
    public R<AiChatResult> innerChat(@RequestBody AiChatRequest request)
    {
        String prompt = request.getPrompt() == null ? "" : request.getPrompt().trim();
        if (prompt.isEmpty())
        {
            return R.fail("prompt 不能为空");
        }
        String[] modelCode = new String[1];
        String content = directChatService.call(prompt, request.getTimeoutSeconds(), modelCode);
        return R.ok(new AiChatResult(content, modelCode[0]));
    }
}
