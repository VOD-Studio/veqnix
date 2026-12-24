package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.dto.ChatRequest;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * AI 对话编排服务接口
 *
 * @author lxq
 */
public interface IAiChatService
{
    /**
     * SSE 流式对话
     *
     * @param userId  当前登录用户ID
     * @param request 对话请求
     * @return SseEmitter（事件：session / status / message / done / error）
     */
    SseEmitter chat(Long userId, String username, boolean admin, ChatRequest request);
}
