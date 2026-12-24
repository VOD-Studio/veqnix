package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.util.ThinkStreamFilter;
import com.lxq.common.core.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * 大模型直调服务（内部接口 /chat/inner 的实现）：供其他微服务经 lxq-api-ai 调用，
 * 无会话/消息落库，用"当前启用模型"同步回答一段提示词并返回纯文本。
 * 大模型相关的配置、构建、调用全部收敛在 ai 模块内，调用方零模型依赖。
 *
 * @author lxq
 */
@Service
public class AiDirectChatService
{
    private static final Logger log = LoggerFactory.getLogger(AiDirectChatService.class);

    /** 默认单次调用超时（秒） */
    private static final int DEFAULT_TIMEOUT_SECONDS = 60;

    private final AiModelManager modelManager;

    public AiDirectChatService(AiModelManager modelManager)
    {
        this.modelManager = modelManager;
    }

    /**
     * 直调当前启用模型
     *
     * @param prompt 完整提示词
     * @param timeoutSeconds 超时秒数（空/非正数取默认 60s）
     * @param modelCodeOut 长度为 1 的数组，用于带出实际使用的模型标识（避免再查一次）
     */
    public String call(String prompt, Integer timeoutSeconds, String[] modelCodeOut)
    {
        int timeout = (timeoutSeconds == null || timeoutSeconds <= 0) ? DEFAULT_TIMEOUT_SECONDS : timeoutSeconds;
        try
        {
            String content = CompletableFuture.supplyAsync(() -> {
                ChatResponse response = modelManager.getCurrent().call(new Prompt(prompt));
                if (response == null || response.getResult() == null || response.getResult().getOutput() == null)
                {
                    return "";
                }
                String text = response.getResult().getOutput().getText();
                // 思考型模型可能把 <think> 块内联进正文：剥离后再返回，
                // 保护调用方（HR 筛选流等）的 JSON/结构化解析不被思考文字污染
                return ThinkStreamFilter.strip(text)[1];
            }).get(timeout, TimeUnit.SECONDS);
            if (modelCodeOut != null && modelCodeOut.length > 0)
            {
                modelCodeOut[0] = modelManager.getActiveModelCode();
            }
            return content;
        }
        catch (Exception e)
        {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            log.warn("[AiDirectChat] 直调失败: {}", cause.getMessage());
            throw new ServiceException("模型调用失败：" + cause.getMessage());
        }
    }
}
