package com.lxq.monomer.config;

import com.lxq.common.core.event.BackendActivated;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quartz.Scheduler;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BackendActivationTest
{
    @EnableScheduling
    static class Tick
    {
        final CountDownLatch ran = new CountDownLatch(1);

        @Scheduled(fixedDelay = 50)
        public void run() { ran.countDown(); }
    }

    @Test
    void springLifecycleStartsNeitherSchedulerOnStandby()
    {
        new ApplicationContextRunner()
                .withPropertyValues("lxq.deploy.managed=true")
                .withUserConfiguration(BackendActivation.class, QuartzConfig.class, Tick.class)
                .run(context -> {
                    var tick = context.getBean(Tick.class);
                    assertFalse(tick.ran.await(350, TimeUnit.MILLISECONDS));
                    assertFalse(context.getBean(Scheduler.class).isStarted());
                    context.getBean(org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler.class).start();
                    assertTrue(tick.ran.await(2, TimeUnit.SECONDS));
                });
    }

    @Test
    void standbyDoesNotRunWorkUntilPromoted(@TempDir Path dir) throws Exception
    {
        var activation = new BackendActivation();
        var tasks = BackendActivation.taskScheduler();
        tasks.afterPropertiesSet();
        var quartz = mock(Scheduler.class);
        var events = new AtomicInteger();
        var ran = new CountDownLatch(1);
        try
        {
            tasks.scheduleWithFixedDelay(ran::countDown, Duration.ofMillis(50));
            activation.awaitActivation(dir, tasks, quartz, event -> {
                assertInstanceOf(BackendActivated.class, event);
                events.incrementAndGet();
            });
            assertTrue(Files.exists(dir.resolve("lxq-ready")));
            assertFalse(ran.await(400, TimeUnit.MILLISECONDS));
            verifyNoInteractions(quartz);
            assertEquals(0, events.get());
            Files.createFile(dir.resolve("lxq-active"));
            assertTrue(ran.await(3, TimeUnit.SECONDS));
            org.awaitility.Awaitility.await().until(() -> Files.exists(dir.resolve("lxq-running")));
            verify(quartz).start();
            assertEquals(1, events.get());
        }
        finally
        {
            activation.shutdown();
            tasks.destroy();
        }
    }
}
