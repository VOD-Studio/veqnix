package com.lxq.monomer.filter;

import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.exception.CaptchaException;
import com.lxq.common.core.utils.JwtUtils;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.auth.AuthenticatedRequest;
import com.lxq.common.security.service.TokenService;
import com.lxq.monomer.properties.SecurityProperties;
import com.lxq.monomer.service.ValidateCodeService;
import com.lxq.system.api.domain.SysRole;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.mapper.SysUserMapper;
import com.lxq.system.service.ISysPermissionService;
import com.lxq.system.service.impl.SysPermissionServiceImpl;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 鉴权链过滤器回归：受控身份头不可伪造、路径判定与 MVC 路由一致、无邮箱账号可正常握手。
 */
class SecurityFiltersTest
{
    private final SecurityProperties properties = new SecurityProperties();

    private RedisService redisService;

    private AuthenticationFilter authFilter;

    @BeforeEach
    void setUp()
    {
        properties.getIgnore().setWhites(List.of("/auth/login", "/forum/browse/**"));
        properties.getCaptcha().setEnabled(true);
        redisService = mock(RedisService.class);
        authFilter = new AuthenticationFilter();
        ReflectionTestUtils.setField(authFilter, "securityProperties", properties);
        ReflectionTestUtils.setField(authFilter, "redisService", redisService);
        ISysPermissionService permissionService = mock(ISysPermissionService.class);
        when(permissionService.loadLoginPermissions(any())).thenReturn(true);
        ReflectionTestUtils.setField(authFilter, "permissionService", permissionService);
    }

    private static MockHttpServletRequest request(String method, String requestUri, String servletPath)
    {
        MockHttpServletRequest request = new MockHttpServletRequest(method, requestUri);
        request.setServletPath(servletPath);
        return request;
    }

    // ============ AuthenticationFilter ============

    @Test
    void whitelistedRequestCannotSmuggleIdentityOrInnerSource() throws Exception
    {
        MockHttpServletRequest request = request("GET", "/forum/browse/posts", "/forum/browse/posts");
        request.addHeader("user_id", "1");
        request.addHeader("Username", "admin");
        request.addHeader("USER_KEY", "forged");
        request.addHeader("From-Source", SecurityConstants.INNER);
        request.addHeader("Accept", "application/json");
        MockFilterChain chain = new MockFilterChain();

        authFilter.doFilter(request, new MockHttpServletResponse(), chain);

        HttpServletRequest passed = (HttpServletRequest) chain.getRequest();
        assertNotNull(passed, "白名单应放行");
        assertNull(passed.getHeader(SecurityConstants.DETAILS_USER_ID));
        assertNull(passed.getHeader(SecurityConstants.DETAILS_USERNAME));
        assertNull(passed.getHeader(SecurityConstants.USER_KEY));
        assertNull(passed.getHeader(SecurityConstants.FROM_SOURCE));
        assertTrue(Collections.list(passed.getHeaders(SecurityConstants.FROM_SOURCE)).isEmpty());
        List<String> names = Collections.list(passed.getHeaderNames());
        assertTrue(names.stream().noneMatch(n -> n.equalsIgnoreCase("user_id") || n.equalsIgnoreCase("from-source")
                || n.equalsIgnoreCase("username") || n.equalsIgnoreCase("user_key")), names.toString());
        assertEquals("application/json", passed.getHeader("Accept"), "非受控头照常透传");
    }

    @Test
    void authenticatedRequestUsesTokenIdentityNotClientHeaders() throws Exception
    {
        String jwt = JwtUtils.createToken(Map.of(SecurityConstants.USER_KEY, "uk-1",
                SecurityConstants.DETAILS_USER_ID, 42L, SecurityConstants.DETAILS_USERNAME, "alice"));
        LoginUser session = loginUser("1");
        when(redisService.<LoginUser>getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "uk-1")).thenReturn(session);
        MockHttpServletRequest request = request("GET", "/system/user/list", "/system/user/list");
        request.addHeader("Authorization", "Bearer " + jwt);
        request.addHeader("User_Id", "1");
        request.addHeader("from-source", SecurityConstants.INNER);
        MockFilterChain chain = new MockFilterChain();

        authFilter.doFilter(request, new MockHttpServletResponse(), chain);

        HttpServletRequest passed = (HttpServletRequest) chain.getRequest();
        assertNotNull(passed);
        assertEquals("42", passed.getHeader(SecurityConstants.DETAILS_USER_ID));
        assertEquals("42", passed.getHeader("USER_ID"), "大小写不同的取法也只能拿到注入值");
        assertEquals("alice", passed.getHeader(SecurityConstants.DETAILS_USERNAME));
        assertNull(passed.getHeader(SecurityConstants.FROM_SOURCE));
        verify(redisService).getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "uk-1");
        verifyNoMoreInteractions(redisService);
    }

    @Test
    void currentRoleGrantsAndRevocationsApplyToTheSameLoginSession() throws Exception
    {
        LoginUser session = loginUser("1");
        session.getSysUser().setUserId(42L);
        session.setRoles(Set.of("former"));
        session.setPermissions(Set.of("system:user:remove"));
        String sessionKey = "delegated-admin";
        when(redisService.<LoginUser>getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + sessionKey)).thenReturn(session);
        String jwt = JwtUtils.createToken(Map.of(SecurityConstants.USER_KEY, sessionKey,
                SecurityConstants.DETAILS_USER_ID, 42L, SecurityConstants.DETAILS_USERNAME, "wx_user"));

        SysUserMapper userMapper = mock(SysUserMapper.class);
        ReflectionTestUtils.setField(authFilter, "permissionService", new SysPermissionServiceImpl(userMapper));

        SysRole monitor = new SysRole(10L);
        monitor.setRoleKey("monitor_reader, admin, *");
        monitor.setPermissions(Set.of("monitor:online:list, monitor:server"));
        SysRole users = new SysRole(11L);
        users.setRoleKey("user_reader");
        users.setPermissions(Set.of("system:user:list"));
        SysUser granted = new SysUser(42L);
        granted.setDeptId(100L);
        granted.setRoles(List.of(monitor, users));
        SysUser revoked = new SysUser(42L);
        revoked.setRoles(List.of());
        when(userMapper.selectUserAuthorization(42L)).thenReturn(granted, revoked, null);

        MockHttpServletRequest onlineRequest = request("GET", "/system/online/list", "/system/online/list");
        onlineRequest.addHeader("Authorization", "Bearer " + jwt);
        authFilter.doFilter(onlineRequest, new MockHttpServletResponse(), (req, res) -> {
            LoginUser current = AuthenticatedRequest.getLoginUser((HttpServletRequest) req);
            assertEquals(Set.of("monitor:online:list", "monitor:server", "system:user:list"), current.getPermissions());
            assertEquals(Set.of("monitor_reader", "user_reader"), current.getRoles());
            assertEquals(100L, current.getSysUser().getDeptId());
            assertEquals(Set.of("system:user:list"), current.getSysUser().getRoles().get(1).getPermissions());
        });

        MockHttpServletRequest userListRequest = request("GET", "/system/user/list", "/system/user/list");
        userListRequest.addHeader("Authorization", "Bearer " + jwt);
        authFilter.doFilter(userListRequest, new MockHttpServletResponse(), (req, res) -> {
            LoginUser current = AuthenticatedRequest.getLoginUser((HttpServletRequest) req);
            assertTrue(current.getPermissions().isEmpty());
            assertTrue(current.getRoles().isEmpty());
            assertTrue(current.getSysUser().getRoles().isEmpty());
        });

        MockFilterChain stopped = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        authFilter.doFilter(userListRequest, response, stopped);
        assertNull(stopped.getRequest());
        assertTrue(response.getContentAsString().contains("401"));
    }

    @Test
    void whitelistIsJudgedOnTheNormalizedPathMvcRoutes() throws Exception
    {
        // 原始 URI 带 ;参数，MVC 仍路由到 /auth/login：白名单判定应与之一致
        MockFilterChain allowed = new MockFilterChain();
        authFilter.doFilter(request("POST", "/auth/login;jsessionid=x", "/auth/login"), new MockHttpServletResponse(), allowed);
        assertNotNull(allowed.getRequest());

        // 原始 URI 形似白名单前缀，归一化后实为受保护路径：必须要求令牌
        MockFilterChain blocked = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        authFilter.doFilter(request("GET", "/forum/browse/..;/system/user/list", "/system/user/list"), response, blocked);
        assertNull(blocked.getRequest(), "归一化后不在白名单，未带令牌不得放行");
        assertTrue(response.getContentAsString().contains("401"), response.getContentAsString());
    }

    // ============ MonomerCaptchaFilter ============

    @Test
    void captchaIsEnforcedEvenWithPathParameters() throws Exception
    {
        ValidateCodeService codeService = mock(ValidateCodeService.class);
        doThrow(new CaptchaException("验证码不能为空")).when(codeService).checkCaptcha(any(), any());
        MonomerCaptchaFilter filter = new MonomerCaptchaFilter();
        ReflectionTestUtils.setField(filter, "securityProperties", properties);
        ReflectionTestUtils.setField(filter, "validateCodeService", codeService);
        MockHttpServletRequest request = request("POST", "/auth/login;x=1", "/auth/login");
        request.setContent("{\"username\":\"admin\",\"password\":\"guess\"}".getBytes());
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        assertNull(chain.getRequest(), "/auth/login;x 不能绕过验证码");
        assertTrue(response.getContentAsString().contains("验证码不能为空"), response.getContentAsString());
    }

    @Test
    void captchaEmptyBodyIsRejectedWithMessage() throws Exception
    {
        ValidateCodeService codeService = mock(ValidateCodeService.class);
        doThrow(new CaptchaException("验证码不能为空")).when(codeService).checkCaptcha(null, null);
        MonomerCaptchaFilter filter = new MonomerCaptchaFilter();
        ReflectionTestUtils.setField(filter, "securityProperties", properties);
        ReflectionTestUtils.setField(filter, "validateCodeService", codeService);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request("POST", "/auth/login", "/auth/login"), response, new MockFilterChain());

        assertTrue(response.getContentAsString().contains("验证码不能为空"), response.getContentAsString());
    }

    // ============ 已认证但没有验证邮箱的会话 ============

    private static LoginUser loginUser(String emailVerified)
    {
        SysUser user = new SysUser();
        user.setUserName("wx_user");
        user.setEmailVerified(emailVerified);
        LoginUser loginUser = new LoginUser();
        loginUser.setSysUser(user);
        loginUser.setUsername("wx_user");
        return loginUser;
    }

     private MockHttpServletRequest authenticated(String path, String verified)
    {
        when(redisService.<LoginUser>getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + "uk-9")).thenReturn(loginUser(verified));
        String jwt = JwtUtils.createToken(Map.of(SecurityConstants.USER_KEY, "uk-9",
                SecurityConstants.DETAILS_USER_ID, 9L, SecurityConstants.DETAILS_USERNAME, "wx_user"));
        MockHttpServletRequest request = request("GET", path, path);
        if (path.equals("/ws/chat"))
        {
            request.addHeader("Upgrade", "websocket");
            request.addHeader("Sec-WebSocket-Protocol", "lxq-im, " + jwt);
        }
        else
        {
            request.addHeader("Authorization", "Bearer " + jwt);
        }
        return request;
    }

    @Test
    void userWithoutVerifiedEmailCanUseWebSocket() throws Exception
    {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        authFilter.doFilter(authenticated("/ws/chat", "0"), response, chain);

        assertNotNull(chain.getRequest(), "未绑定邮箱不影响 IM WebSocket 握手");
    }

    @Test
    void userWithoutVerifiedEmailCanReachAuthenticatedPortalApis() throws Exception
    {
        MockFilterChain chain = new MockFilterChain();

        authFilter.doFilter(authenticated("/api/game/rooms", "0"), new MockHttpServletResponse(), chain);

        assertNotNull(chain.getRequest());
    }

    @Test
    void verifiedUserPassesAndSessionLookupUsesInjectedUserKey() throws Exception
    {
        MockFilterChain chain = new MockFilterChain();

        MockHttpServletRequest request = authenticated("/ws/chat", "1");
        authFilter.doFilter(request, new MockHttpServletResponse(), chain);

        assertNotNull(chain.getRequest());
        TokenService tokenService = new TokenService();
        ReflectionTestUtils.setField(tokenService, "redisService", redisService);
        ServletServerHttpRequest handshake = new ServletServerHttpRequest((HttpServletRequest) chain.getRequest());
        String token = request.getHeader("Sec-WebSocket-Protocol").substring("lxq-im, ".length());
        AuthenticatedRequest resolved = tokenService.getWebSocketSession(handshake, token);
        assertEquals("uk-9", JwtUtils.getUserKey(resolved.claims()));
        assertEquals("wx_user", resolved.loginUser().getUsername());
        assertNull(tokenService.getWebSocketSession(handshake, "unrelated"));
        verify(redisService).getCacheObject(anyString());
        verifyNoMoreInteractions(redisService);
    }
}
