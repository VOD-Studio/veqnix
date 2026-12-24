package com.lxq.cloud.module.ai.config;

import com.lxq.cloud.module.ai.service.AiModelManager;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 大模型接入配置（OpenAI 兼容协议：Kimi / 阿里云百炼 / 自定义端点）。
 * 说明：Nacos 配置里 spring.ai.model.chat=none 关闭自动装配；
 * 实际模型由 AiModelManager 按数据库 ai_model_config 启用行动态构建（无启用行时
 * 回退 Nacos spring.ai.openai.* 兜底），经 DelegatingChatModel 逐请求路由，
 * 页面切换启用模型即可热生效，无需重启。
 * <p>
 * 双 ChatClient：kimiChatClient（文本对话，@Primary——对话编排/上下文压缩按类型注入）
 * 与 visionChatClient（视觉多模态，含图消息时由编排侧显式选用）。
 *
 * @author lxq
 */
@Configuration
public class ChatModelConfig
{
    @Bean("aiGenerationExecutor")
    public ThreadPoolTaskExecutor aiGenerationExecutor(@Value("${ai.generation.workers:8}") int workers)
    {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        int capacity = Math.max(1, workers);
        executor.setCorePoolSize(capacity);
        executor.setMaxPoolSize(capacity);
        executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("ai-generation-");
        return executor;
    }

    @Bean
    public DelegatingChatModel delegatingChatModel(AiModelManager aiModelManager)
    {
        return DelegatingChatModel.chat(aiModelManager);
    }

    @Bean
    public DelegatingChatModel visionDelegatingChatModel(AiModelManager aiModelManager)
    {
        return DelegatingChatModel.vision(aiModelManager);
    }

    @Bean
    @Primary
    public ChatClient kimiChatClient(@Qualifier("delegatingChatModel") DelegatingChatModel delegatingChatModel)
    {
        return ChatClient.builder(delegatingChatModel).build();
    }

    @Bean
    public ChatClient visionChatClient(@Qualifier("visionDelegatingChatModel") DelegatingChatModel visionDelegatingChatModel)
    {
        return ChatClient.builder(visionDelegatingChatModel).build();
    }

    /**
     * AI 对话编排线程池（SSE 异步推送）。
     *
     * <p>核心数 = 最大数：JDK 线程池只有队列满了才会扩到核心数以上，原先核心 4 / 队列 200 实际只有 4 路并发，
     * 第 5 个用户起排队等前面的大模型流（10~60 秒）结束。空闲时允许核心线程回收。
     * 平台通用 @Async 不走本池（见 lxq-monomer 的 AsyncExecutorConfig），长流不会拖住操作日志等异步任务。</p>
     */
    @Bean("aiChatExecutor")
    @Primary
    public ThreadPoolTaskExecutor aiChatExecutor()
    {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(32);
        executor.setMaxPoolSize(32);
        executor.setAllowCoreThreadTimeOut(true);
        executor.setKeepAliveSeconds(60);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("ai-chat-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }
}
