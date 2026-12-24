package com.lxq.ai.api;

import com.lxq.ai.api.domain.AiChatRequest;
import com.lxq.ai.api.domain.AiChatResult;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * AI 大模型对话服务（模型配置/密钥/服务商统一由 lxq-modules-ai 维护，
 * 其他微服务经此直调"当前启用模型"，无需自行接入任何大模型 SDK）
 *
 * @author lxq
 */
public interface RemoteAiChatService
{
    /**
     * 直调当前启用模型（内部接口，无会话落库，同步返回纯文本）。
     * 注意：平台 FeignRequestInterceptor 不会自动附加 from-source 头，
     * 此处必须显式声明头参数，由调用方传 SecurityConstants.INNER。
     */
    @PostMapping("/chat/inner")
    R<AiChatResult> chat(@RequestHeader(SecurityConstants.FROM_SOURCE) String source,
                         @RequestBody AiChatRequest request);
}
