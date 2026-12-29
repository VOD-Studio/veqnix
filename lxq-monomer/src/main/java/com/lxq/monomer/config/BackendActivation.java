package com.lxq.monomer.config;

import com.lxq.common.core.event.BackendActivated;
import jakarta.annotation.PreDestroy;
import org.quartz.Scheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** 只有旧实例退出后，发布脚本才在新容器自己的可写层留下激活标记。重启保留，重建清空。 */
@Configuration(proxyBeanMethods = false)
public class BackendActivation
{
    private static final Logger log = LoggerFactory.getLogger(BackendActivation.class);
    private final ScheduledExecutorService watcher = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "backend-activation");
        thread.setDaemon(true);
        return thread;
    });

    @Value("${lxq.deploy.managed:false}")
    private boolean managed;

    @Bean
    @ConditionalOnProperty(name = "lxq.deploy.managed", havingValue = "true")
    static ThreadPoolTaskScheduler taskScheduler()
    {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler() {
            @Override
            public boolean isAutoStartup() { return false; }

            @Override
            public void afterPropertiesSet()
            {
                super.afterPropertiesSet();
                stop();
            }
        };
        scheduler.setThreadNamePrefix("scheduling-");
        return scheduler;
    }

    @EventListener
    public void ready(ApplicationReadyEvent event) throws IOException
    {
        var context = event.getApplicationContext();
        if (!managed)
        {
            context.publishEvent(new BackendActivated());
            return;
        }
        try (var redis = context.getBean(RedisConnectionFactory.class).getConnection())
        {
            if (!"PONG".equals(redis.ping())) throw new IOException("Redis 探活失败");
        }
        awaitActivation(Path.of("/tmp"), context.getBean(ThreadPoolTaskScheduler.class),
                context.getBean(Scheduler.class), context);
    }

    void awaitActivation(Path dir, ThreadPoolTaskScheduler tasks, Scheduler quartz,
                         ApplicationEventPublisher events) throws IOException
    {
        Files.deleteIfExists(dir.resolve("lxq-running"));
        Files.writeString(dir.resolve("lxq-ready"), "ready");
        watcher.scheduleWithFixedDelay(() -> {
            if (!Files.exists(dir.resolve("lxq-active"))) return;
            try
            {
                quartz.start();
                tasks.start();
                events.publishEvent(new BackendActivated());
                Files.writeString(dir.resolve("lxq-running"), "active");
                log.info("已接管后台任务");
            }
            catch (Exception ex)
            {
                log.error("后台任务接管失败", ex);
            }
            finally
            {
                watcher.shutdown();
            }
        }, 0, 250, TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    void shutdown()
    {
        watcher.shutdownNow();
    }
}
