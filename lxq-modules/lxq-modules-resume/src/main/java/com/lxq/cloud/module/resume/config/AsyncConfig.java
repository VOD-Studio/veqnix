package com.lxq.cloud.module.resume.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * 异步线程池：5 路并行评分使用
 */
@Configuration
public class AsyncConfig {

    @Bean("scoreExecutor")
    public Executor scoreExecutor() {
        return Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "score-agent-" + r.hashCode());
            t.setDaemon(true);
            return t;
        });
    }
}
