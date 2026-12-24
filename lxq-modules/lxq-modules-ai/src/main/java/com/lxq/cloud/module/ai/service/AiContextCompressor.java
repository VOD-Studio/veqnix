package com.lxq.cloud.module.ai.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * 上下文压缩器：消息数超过阈值时，把窗口外的历史交给大模型蒸馏成 context_summary，
 * 控制多轮对话的 token 成本。
 *
 * @author lxq
 */
@Service
public class AiContextCompressor
{
    private static final Logger log = LoggerFactory.getLogger(AiContextCompressor.class);

    private final ChatClient chatClient;
    private final ThreadPoolTaskExecutor executor;

    public AiContextCompressor(ChatClient chatClient, @Qualifier("aiChatExecutor") ThreadPoolTaskExecutor executor)
    {
        this.chatClient = chatClient;
        this.executor = executor;
    }

    /**
     * 压缩历史消息为摘要（异步，超时 60s 兜底返回原文截断）
     */
    public String compress(String previousSummary, List<String> oldMessages)
    {
        if (oldMessages == null || oldMessages.isEmpty())
        {
            return previousSummary;
        }
        StringBuilder input = new StringBuilder();
        if (previousSummary != null && !previousSummary.isEmpty())
        {
            input.append("已有摘要：").append(previousSummary).append("\n\n");
        }
        input.append("待压缩的对话：\n");
        for (int i = 0; i < oldMessages.size(); i++)
        {
            input.append(i % 2 == 0 ? "用户: " : "助手: ").append(oldMessages.get(i)).append('\n');
        }
        try
        {
            return CompletableFuture.supplyAsync(() -> chatClient.prompt()
                    .system("你是对话摘要助手。将输入的多轮对话压缩为不超过300字的中文摘要，保留：业务主题、涉及的数据结论、用户偏好。只输出摘要正文。")
                    .user(input.toString())
                    .call()
                    .content(), executor)
                    .get(60, TimeUnit.SECONDS);
        }
        catch (Exception e)
        {
            log.warn("[AI-Compressor] 摘要失败，降级为截断: {}", e.getMessage());
            String joined = String.join(" ", oldMessages);
            return (previousSummary != null ? previousSummary + " " : "") + (joined.length() > 500 ? joined.substring(0, 500) : joined);
        }
    }
}
