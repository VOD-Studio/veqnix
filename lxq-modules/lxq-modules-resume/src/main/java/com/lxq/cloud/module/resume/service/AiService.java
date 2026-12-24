package com.lxq.cloud.module.resume.service;

import com.lxq.ai.api.RemoteAiChatService;
import com.lxq.ai.api.domain.AiChatRequest;
import com.lxq.ai.api.domain.AiChatResult;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * AI 调用封装（本模块不持有任何大模型依赖，统一经 lxq-api-ai 调用 lxq-modules-ai）：
 * <ul>
 *   <li>模型选择/密钥/服务商配置由 ai 模块"模型配置管理"统一维护，切换即时生效（无需重启本服务）</li>
 *   <li>hr.ai.mock=true 时不调用大模型（调用方使用本地确定性逻辑），无需模型即可跑通全流程</li>
 *   <li>带超时（hr.ai.timeout-seconds，透传给 ai 模块执行）与重试（hr.ai.retry-times）</li>
 * </ul>
 */
@Slf4j
@Service
public class AiService {

    private final RemoteAiChatService remoteAiChatService;

    @Value("${hr.ai.mock:false}")
    private boolean mock;

    @Value("${hr.ai.timeout-seconds:60}")
    private int timeoutSeconds;

    @Value("${hr.ai.retry-times:3}")
    private int retryTimes;

    public AiService(RemoteAiChatService remoteAiChatService) {
        this.remoteAiChatService = remoteAiChatService;
    }

    public boolean isMock() {
        return mock;
    }

    /**
     * 调用大模型；mock 模式返回空串。失败重试后仍失败则抛异常（由调用方决定降级策略）。
     */
    public String chat(String promptText) {
        if (mock) {
            return "";
        }
        Exception last = null;
        for (int i = 1; i <= retryTimes; i++) {
            try {
                R<AiChatResult> result = remoteAiChatService.chat(SecurityConstants.INNER,
                        new AiChatRequest(promptText, timeoutSeconds));
                if (result != null && result.getCode() == R.SUCCESS && result.getData() != null) {
                    return result.getData().getContent();
                }
                throw new RuntimeException(result == null ? "AI 服务无响应" : result.getMsg());
            } catch (Exception e) {
                last = e;
                log.warn("AI 调用第 {}/{} 次失败: {}", i, retryTimes, e.getMessage());
            }
        }
        throw new RuntimeException("AI 调用重试 " + retryTimes + " 次后仍失败", last);
    }

    /**
     * 调用大模型，失败时降级为默认值（不阻断流程）
     */
    public String chatOrDefault(String promptText, String defaultValue) {
        try {
            String result = chat(promptText);
            return (result == null || result.isBlank()) ? defaultValue : result;
        } catch (Exception e) {
            log.warn("AI 调用失败，使用降级值: {}", e.getMessage());
            return defaultValue;
        }
    }
}
