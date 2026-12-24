package com.lxq.cloud.module.game.config;

import com.lxq.cloud.module.game.websocket.GameHandshakeInterceptor;
import com.lxq.cloud.module.game.websocket.GameWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * 游戏 WebSocket 端点配置（/ws/game；@EnableWebSocket 已由 im 的 ImWebSocketConfig 声明，
 * 此处只追加 handler 注册——同一工程多 WebSocketConfigurer 是 Spring 原生用法，互不干扰）。
 *
 * @author lxq
 */
@Configuration
@RequiredArgsConstructor
public class GameWebSocketConfig implements WebSocketConfigurer
{
    private final GameWebSocketHandler webSocketHandler;

    private final GameHandshakeInterceptor handshakeInterceptor;

    @Value("${game.websocket.allowed-origin-patterns:*}")
    private String allowedOriginPatterns;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry)
    {
        String[] origins = allowedOriginPatterns.split("\\s*,\\s*");
        registry.addHandler(webSocketHandler, "/ws/game")
                .addInterceptors(handshakeInterceptor)
                .setAllowedOriginPatterns(origins);
    }
}
