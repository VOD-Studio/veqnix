package com.lxq.cloud.module.im.websocket;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * WebSocket 空闲连接清扫器：兜底回收"静默死亡"的客户端（断网/休眠后不发 close 帧）。
 *
 * <p>依赖注册表的入站活跃时间（连接与任意入站帧刷新；客户端心跳 25s 一拍），
 * 90 秒无入站即主动关闭——与会话空闲阈值、Redis 在线键 TTL 同步。
 * 容器的 maxIdleTimeout 在嵌入式 Tomcat 下未被驱动（实测不生效），故自带守护线程轮询。</p>
 *
 * @author lxq
 */
@Component
public class ImWebSocketIdleSweeper
{
    private static final Logger log = LoggerFactory.getLogger(ImWebSocketIdleSweeper.class);

    /** 判死阈值（毫秒）：与 ImWebSocketHandler.IDLE_TIMEOUT_MS、在线键 90s TTL 对齐 */
    private static final long MAX_IDLE_MILLIS = 90_000;

    /** 轮询间隔（毫秒） */
    private static final long SWEEP_INTERVAL_MILLIS = 30_000;

    private final ImSessionRegistry sessionRegistry;

    private Thread sweeperThread;

    private volatile boolean running = false;

    public ImWebSocketIdleSweeper(ImSessionRegistry sessionRegistry)
    {
        this.sessionRegistry = sessionRegistry;
    }

    @PostConstruct
    public void start()
    {
        running = true;
        sweeperThread = new Thread(this::sweepLoop, "im-ws-idle-sweeper");
        sweeperThread.setDaemon(true);
        sweeperThread.start();
    }

    @PreDestroy
    public void stop()
    {
        running = false;
        if (sweeperThread != null)
        {
            sweeperThread.interrupt();
        }
    }

    private void sweepLoop()
    {
        while (running)
        {
            try
            {
                Thread.sleep(SWEEP_INTERVAL_MILLIS);
                int closed = sessionRegistry.closeIdleSessions(MAX_IDLE_MILLIS);
                if (closed > 0)
                {
                    log.info("聊天 WebSocket 空闲回收：关闭 {} 个无心跳连接", closed);
                }
            }
            catch (InterruptedException exception)
            {
                Thread.currentThread().interrupt();
                return;
            }
            catch (RuntimeException exception)
            {
                log.warn("聊天 WebSocket 空闲清扫异常，reason={}", String.valueOf(exception));
            }
        }
    }
}
