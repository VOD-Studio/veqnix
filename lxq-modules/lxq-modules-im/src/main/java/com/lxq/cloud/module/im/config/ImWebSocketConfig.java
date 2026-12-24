package com.lxq.cloud.module.im.config;

import com.lxq.cloud.module.im.websocket.ImHandshakeInterceptor;
import com.lxq.cloud.module.im.websocket.ImWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * 即时聊天 WebSocket 端点配置。
 *
 * @author lxq
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class ImWebSocketConfig implements WebSocketConfigurer
{
    private final ImWebSocketHandler webSocketHandler;
    private final ImHandshakeInterceptor handshakeInterceptor;

    @Value("${im.websocket.allowed-origin-patterns:*}")
    private String allowedOriginPatterns;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry)
    {
        String[] origins = allowedOriginPatterns.split("\\s*,\\s*");
        registry.addHandler(webSocketHandler, "/ws/chat")
                .addInterceptors(handshakeInterceptor)
                .setAllowedOriginPatterns(origins);
    }
}
