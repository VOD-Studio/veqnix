package com.lxq.cloud.module.ai.knowledge.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 知识库索引专用线程池。
 *
 * <p>解析 PDF / 调向量模型动辄数十秒，不能占 aiChatExecutor（对话 SSE 的 32 路并发）也不能占平台通用 @Async 池
 * （操作日志等短任务）。1 个常驻线程串行建索引——文档上传是低频后台操作，串行还能避免多个大文档同时吃满内存；
 * 队列满时直接拒绝（抛 TaskRejectedException），由服务层把文档标 FAILED 提示稍后重试，而不是回退到调用线程。</p>
 *
 * @author lxq
 */
@Configuration
public class KnowledgeConfig
{
    @Bean("kbIndexExecutor")
    public ThreadPoolTaskExecutor kbIndexExecutor()
    {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(100);
        executor.setKeepAliveSeconds(60);
        executor.setAllowCoreThreadTimeOut(true);
        executor.setThreadNamePrefix("kb-index-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }
}
