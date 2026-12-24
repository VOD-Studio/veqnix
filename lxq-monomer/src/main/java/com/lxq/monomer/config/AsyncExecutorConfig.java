package com.lxq.monomer.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 平台通用 @Async 默认执行器（操作日志异步落库、IM 离线补发、AI 技能统计等）。
 *
 * <p>未显式配置时 Spring 按类型取 TaskExecutor，拿到的是标了 @Primary 的 aiChatExecutor——
 * 这些短任务会排在大模型长流（单次 10~60 秒）后面，几个人同时和 AI 对话时操作日志、离线消息补发都被拖住。
 * 这里显式指定独立线程池；需要 AI 线程池的地方一律 @Qualifier("aiChatExecutor") 注入，不受影响。</p>
 *
 * @author lxq
 */
@Configuration
public class AsyncExecutorConfig implements AsyncConfigurer
{
    private static final Logger log = LoggerFactory.getLogger(AsyncExecutorConfig.class);

    @Bean("platformAsyncExecutor")
    public ThreadPoolTaskExecutor platformAsyncExecutor()
    {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(8);
        executor.setMaxPoolSize(8);
        executor.setAllowCoreThreadTimeOut(true);
        executor.setKeepAliveSeconds(60);
        executor.setQueueCapacity(2000);
        executor.setThreadNamePrefix("async-");
        // 队列满时由调用线程执行：宁可慢也不丢操作日志
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }

    @Override
    public Executor getAsyncExecutor()
    {
        return platformAsyncExecutor();
    }

    @Override
    public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler()
    {
        return (ex, method, params) -> log.error("[Async] {}.{} 执行失败", method.getDeclaringClass().getSimpleName(),
                method.getName(), ex);
    }
}
