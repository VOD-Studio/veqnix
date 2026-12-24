package com.lxq.cloud.module.game.websocket;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 游戏 WebSocket 空闲连接清扫器（与 im 的 ImWebSocketIdleSweeper 同构）。
 *
 * <p>90 秒无入站帧判死（客户端心跳 25s 一拍）；容器 maxIdleTimeout 在嵌入式
 * Tomcat 下不生效（实测），故自带守护线程轮询。
 *
 * @author lxq
 */
@Component
public class GameWebSocketIdleSweeper
{
    private static final Logger log = LoggerFactory.getLogger(GameWebSocketIdleSweeper.class);

    /** 判死阈值（毫秒）：与 GameWebSocketHandler.IDLE_TIMEOUT_MS 对齐 */
    private static final long MAX_IDLE_MILLIS = 90_000;

    /** 轮询间隔（毫秒） */
    private static final long SWEEP_INTERVAL_MILLIS = 30_000;

    private final GameSessionRegistry sessionRegistry;

    private Thread sweeperThread;

    private volatile boolean running = false;

    public GameWebSocketIdleSweeper(GameSessionRegistry sessionRegistry)
    {
        this.sessionRegistry = sessionRegistry;
    }

    @PostConstruct
    public void start()
    {
        running = true;
        sweeperThread = new Thread(this::sweepLoop, "game-ws-idle-sweeper");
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
                    log.info("游戏 WebSocket 空闲回收：关闭 {} 个无心跳连接", closed);
                }
            }
            catch (InterruptedException exception)
            {
                Thread.currentThread().interrupt();
                return;
            }
            catch (RuntimeException exception)
            {
                log.warn("游戏 WebSocket 空闲清扫异常，reason={}", String.valueOf(exception));
            }
        }
    }
}
