package com.lxq.monomer.local;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.lxq.ai.api.RemoteAiChatService;
import com.lxq.ai.api.domain.AiChatRequest;
import com.lxq.ai.api.domain.AiChatResult;
import com.lxq.cloud.module.ai.controller.AiChatController;
import com.lxq.common.core.domain.R;

/**
 * AI 对话本地实现（原 Feign RemoteAiChatService → 直调 ai 模块 AiChatController 的 inner 端点，
 * resume 模块的评分/摘要等节点消费；模型配置/密钥仍由 ai 模块统一维护）。
 *
 * @author lxq
 */
@Service
public class LocalRemoteAiChatService implements RemoteAiChatService
{
    @Autowired
    private AiChatController aiChatController;

    @Override
    public R<AiChatResult> chat(String source, AiChatRequest request)
    {
        return InnerLocalCalls.invoke(() -> aiChatController.innerChat(request));
    }
}
