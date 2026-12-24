package com.lxq.monomer.filter;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

import com.lxq.common.core.constant.CacheConstants;
import com.lxq.cloud.module.im.federation.ImFederationAdapterController;
import com.lxq.cloud.module.im.federation.ImFederationAdapterSecurity;
import com.lxq.common.core.constant.HttpStatus;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.utils.JwtUtils;
import com.lxq.common.core.utils.ServletUtils;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.auth.AuthenticatedRequest;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.service.ISysPermissionService;

import io.jsonwebtoken.Claims;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * 平台鉴权过滤器（原网关 AuthFilter 的 servlet 移植版，order=-200 早于 Spring Security）。
 *
 * <p>语义与网关一致：白名单(security.ignore.whites)放行 → 解析 JWT → Redis 读取 login_tokens:userkey
 * → 读取当前角色授权与数据范围 → 注入 user_key/user_id/username 三个头（供 HeaderInterceptor 使用）
 * → 剥离外部伪造的 from-source 头（保护 @InnerAuth 内部端点）。
 * /ws/chat、/ws/game 握手保留从 Sec-WebSocket-Protocol 第二值取 token 的兼容（浏览器 WS 不能带 Authorization）。
 *
 * @author lxq
 */
@Component
public class AuthenticationFilter implements Filter
{
    private static final Logger log = LoggerFactory.getLogger(AuthenticationFilter.class);

    /** 支持子协议传 token 的 WebSocket 端点（浏览器 WS 不能自定义 Authorization 头） */
    private static final java.util.Set<String> WEBSOCKET_TOKEN_PATHS = java.util.Set.of("/ws/chat", "/ws/game");

    private static final String WEBSOCKET_PROTOCOL_HEADER = "Sec-WebSocket-Protocol";

    /** 各 WS 端点的固定子协议名（取 token 时须排除，避免被当作 JWT 候选） */
    private static final java.util.Set<String> KNOWN_WS_PROTOCOLS = java.util.Set.of("lxq-im", "lxq-game");

    @Autowired
    private com.lxq.monomer.properties.SecurityProperties securityProperties;

    @Autowired
    private RedisService redisService;

    @Autowired
    private ISysPermissionService permissionService;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException
    {
        HttpServletRequest httpRequest = (HttpServletRequest) request;
        String url = RequestPaths.of(httpRequest);

        if (StringUtils.matches(url, securityProperties.getIgnore().getWhites())
                || url.startsWith(ImFederationAdapterController.PATH + "/"))
        {
            // 白名单不注入身份，但必须剥掉客户端自带的身份头与 from-source：HeaderInterceptor 会把 user_id/username
            // 原样写进 SecurityContextHolder（SecurityUtils.getUserId()、@Log 操作人据此取值），InnerAuthAspect 只认 from-source
            AuthenticatedRequest.set(httpRequest, null);
            chain.doFilter(HeaderInjectedRequest.anonymous(httpRequest), response);
            return;
        }

        String token = getToken(httpRequest);
        if (StringUtils.isEmpty(token))
        {
            unauthorized(response, "令牌不能为空");
            return;
        }
        Claims claims = JwtUtils.parseToken(token);
        if (claims == null)
        {
            unauthorized(response, "令牌已过期或验证不正确！");
            return;
        }
        String userkey = JwtUtils.getUserKey(claims);
        LoginUser loginUser = redisService.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + userkey);
        if (loginUser == null)
        {
            unauthorized(response, "登录状态已过期");
            return;
        }
        String userid = JwtUtils.getUserId(claims);
        String username = JwtUtils.getUserName(claims);
        if (StringUtils.isEmpty(userid) || StringUtils.isEmpty(username))
        {
            unauthorized(response, "令牌验证失败");
            return;
        }
        if (!permissionService.loadLoginPermissions(loginUser))
        {
            unauthorized(response, "账号已停用或不存在");
            return;
        }

        AuthenticatedRequest.set(httpRequest, new AuthenticatedRequest(token, claims, loginUser));
        chain.doFilter(new HeaderInjectedRequest(httpRequest, userkey, userid, username), response);
    }

    private void unauthorized(ServletResponse response, String msg)
    {
        log.error("[鉴权异常处理]错误信息:{}", msg);
        // 与网关行为一致：HTTP 200 + body code=401（前端 request.js 按 body code 判定）
        ServletUtils.renderString((jakarta.servlet.http.HttpServletResponse) response,
                com.alibaba.fastjson2.JSON.toJSONString(com.lxq.common.core.domain.R.fail(HttpStatus.UNAUTHORIZED, msg)));
    }

    private String getToken(HttpServletRequest request)
    {
        String token = request.getHeader(SecurityConstants.AUTHORIZATION_HEADER);
        // 浏览器 WebSocket API 不能自定义 Authorization 请求头；聊天/游戏端点将 JWT 作为
        // 第二个 Sec-WebSocket-Protocol 值传递。仅在真实 WebSocket 握手路径中启用该兼容方式。
        if (StringUtils.isEmpty(token) && isWebSocketHandshake(request))
        {
            token = getWebSocketProtocolToken(request);
        }
        return SecurityUtils.replaceTokenPrefix(token);
    }

    private boolean isWebSocketHandshake(HttpServletRequest request)
    {
        String upgrade = request.getHeader("Upgrade");
        return WEBSOCKET_TOKEN_PATHS.contains(RequestPaths.of(request))
                && "websocket".equalsIgnoreCase(upgrade);
    }

    private String getWebSocketProtocolToken(HttpServletRequest request)
    {
        String protocols = request.getHeader(WEBSOCKET_PROTOCOL_HEADER);
        if (StringUtils.isEmpty(protocols))
        {
            return null;
        }
        for (String protocol : protocols.split(","))
        {
            String candidate = protocol.trim();
            if (StringUtils.isNotEmpty(candidate) && !KNOWN_WS_PROTOCOLS.contains(candidate))
            {
                return candidate;
            }
        }
        return null;
    }

    /**
     * 受控头一律以过滤器为准（对齐网关 mutate.header 行为）：鉴权通过时注入 user_key/user_id/username，
     * 白名单请求三者为空；from-source 无论哪种都剥离。客户端自带的同名头（不分大小写）全部不可见。
     */
    static class HeaderInjectedRequest extends HttpServletRequestWrapper
    {
        private static final java.util.List<String> CONTROLLED = java.util.List.of(SecurityConstants.USER_KEY,
                SecurityConstants.DETAILS_USER_ID, SecurityConstants.DETAILS_USERNAME, SecurityConstants.FROM_SOURCE);

        private final String userKey;

        private final String userId;

        private final String username;

        HeaderInjectedRequest(HttpServletRequest request, String userKey, String userId, String username)
        {
            super(request);
            this.userKey = userKey == null ? null : ServletUtils.urlEncode(userKey);
            this.userId = userId == null ? null : ServletUtils.urlEncode(userId);
            this.username = username == null ? null : ServletUtils.urlEncode(username);
        }

        /** 白名单请求：不注入身份，只剥离受控头 */
        static HeaderInjectedRequest anonymous(HttpServletRequest request)
        {
            return new HeaderInjectedRequest(request, null, null, null);
        }

        @Override
        public String getHeader(String name)
        {
            if (hideAdapterSecret(name))
            {
                return null;
            }
            return isControlled(name) ? injectedValue(name) : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name)
        {
            if (hideAdapterSecret(name))
            {
                return Collections.emptyEnumeration();
            }
            if (!isControlled(name))
            {
                return super.getHeaders(name);
            }
            String value = injectedValue(name);
            return value == null ? Collections.emptyEnumeration() : Collections.enumeration(Collections.singletonList(value));
        }

        @Override
        public Enumeration<String> getHeaderNames()
        {
            java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
            Enumeration<String> original = super.getHeaderNames();
            while (original != null && original.hasMoreElements())
            {
                String name = original.nextElement();
                if (!isControlled(name) && !hideAdapterSecret(name))
                {
                    names.add(name);
                }
            }
            for (String name : CONTROLLED)
            {
                if (injectedValue(name) != null)
                {
                    names.add(name);
                }
            }
            return Collections.enumeration(names);
        }

        private static boolean isControlled(String name)
        {
            return SecurityConstants.USER_KEY.equalsIgnoreCase(name)
                    || SecurityConstants.DETAILS_USER_ID.equalsIgnoreCase(name)
                    || SecurityConstants.DETAILS_USERNAME.equalsIgnoreCase(name)
                    || SecurityConstants.FROM_SOURCE.equalsIgnoreCase(name);
        }

        private boolean hideAdapterSecret(String name)
        {
            return SecurityConstants.AUTHORIZATION_HEADER.equalsIgnoreCase(name)
                    && Boolean.TRUE.equals(getAttribute(ImFederationAdapterSecurity.AUTHENTICATED_REQUEST));
        }

        private String injectedValue(String name)
        {
            if (SecurityConstants.USER_KEY.equalsIgnoreCase(name))
            {
                return userKey;
            }
            if (SecurityConstants.DETAILS_USER_ID.equalsIgnoreCase(name))
            {
                return userId;
            }
            if (SecurityConstants.DETAILS_USERNAME.equalsIgnoreCase(name))
            {
                return username;
            }
            return null;
        }
    }

    /** 注册顺序：最早（对齐网关 -200），先于 Spring Security 与各业务过滤器 */
    @Configuration
    static class Registration
    {
        @Bean
        public FilterRegistrationBean<AuthenticationFilter> authenticationFilterRegistration(AuthenticationFilter filter)
        {
            FilterRegistrationBean<AuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
            registration.setOrder(-200);
            registration.addUrlPatterns("/*");
            registration.setName("authenticationFilter");
            return registration;
        }
    }
}
