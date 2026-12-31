package com.lxq.cloud.module.game.websocket;

import com.lxq.common.core.utils.JwtUtils;
import com.lxq.common.security.auth.AuthenticatedRequest;
import com.lxq.common.security.service.TokenService;
import com.lxq.system.api.model.LoginUser;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.List;
import java.util.Map;

/**
 * 游戏 WebSocket 握手认证（与 im 的 ImHandshakeInterceptor 同构）。
 *
 * <p>浏览器不能为原生 WebSocket 自定义 Authorization 头，固定使用
 * {@code Sec-WebSocket-Protocol: lxq-game, JWT}；JWT 不进 URL，服务端只协商
 * 固定的 {@code lxq-game} 子协议。
 *
 * @author lxq
 */
@Component
@RequiredArgsConstructor
public class GameHandshakeInterceptor implements HandshakeInterceptor
{
    private static final Logger log = LoggerFactory.getLogger(GameHandshakeInterceptor.class);

    public static final String SUB_PROTOCOL = "lxq-game";

    private static final String PROTOCOL_HEADER = "Sec-WebSocket-Protocol";

    private final TokenService tokenService;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes)
    {
        String token = extractToken(request.getHeaders().get(PROTOCOL_HEADER));
        if (token == null)
        {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        try
        {
            AuthenticatedRequest authentication = tokenService.getWebSocketSession(request, token);
            if (authentication == null)
            {
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }
            Claims claims = authentication.claims();
            LoginUser loginUser = authentication.loginUser();
            String claimUserId = JwtUtils.getUserId(claims);
            String claimUserName = JwtUtils.getUserName(claims);
            if (loginUser.getUserid() == null
                    || !String.valueOf(loginUser.getUserid()).equals(claimUserId)
                    || claimUserName == null || !claimUserName.equals(loginUser.getUsername()))
            {
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }
            tokenService.verifyToken(loginUser);
            if (loginUser.isDeviceSession() && claims.getExpiration() != null)
            {
                attributes.put(GameWebSocketAttributes.ACCESS_EXPIRES, claims.getExpiration().getTime());
            }
            attributes.put(GameWebSocketAttributes.USER_ID, loginUser.getUserid());
            attributes.put(GameWebSocketAttributes.USER_NAME, loginUser.getUsername());
            attributes.put(GameWebSocketAttributes.USER_KEY, JwtUtils.getUserKey(claims));
            return true;
        }
        catch (RuntimeException exception)
        {
            // 不记录 JWT 原文，避免令牌进入日志
            log.warn("游戏 WebSocket 握手令牌校验失败");
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception)
    {
        // 无需清理：握手属性由 WebSocketSession 生命周期托管
    }

    private String extractToken(List<String> protocolHeaders)
    {
        if (protocolHeaders == null)
        {
            return null;
        }
        boolean expectedProtocol = false;
        String token = null;
        for (String header : protocolHeaders)
        {
            for (String part : header.split(","))
            {
                String value = part.trim();
                if (SUB_PROTOCOL.equals(value))
                {
                    expectedProtocol = true;
                }
                else if (value.length() >= 16 && value.length() <= 4096
                        && value.chars().filter(ch -> ch == '.').count() == 2)
                {
                    token = value;
                }
            }
        }
        return expectedProtocol ? token : null;
    }
}
