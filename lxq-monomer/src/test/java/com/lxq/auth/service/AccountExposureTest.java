package com.lxq.auth.service;

import com.lxq.auth.controller.TokenController;
import com.lxq.auth.form.LoginBody;
import com.lxq.auth.form.RegisterBody;
import com.lxq.auth.form.ResetPasswordBody;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.game.websocket.GameSessionRegistry;
import com.lxq.cloud.module.game.websocket.GameWebSocketAttributes;
import com.lxq.cloud.module.im.websocket.ImSessionRegistry;
import com.lxq.cloud.module.im.websocket.ImWebSocketAttributes;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.constant.EmailVerificationConstants;
import com.lxq.common.core.context.SecurityContextHolder;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.auth.LoginSessionsRevoked;
import com.lxq.common.security.auth.AuthenticatedRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import com.lxq.common.security.service.TokenService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.RemoteUserService;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.controller.SysProfileController;
import com.lxq.system.domain.ProfilePasswordRequest;
import com.lxq.system.service.ISysUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 账号信息暴露面回归：重置密码踢下线、找回密码不先暴露邮箱是否注册、注册预检不回答邮箱/手机号。
 */
class AccountExposureTest
{
    private static final String EMAIL = "someone@example.com";

    @BeforeEach
    void bindRequest()
    {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    @AfterEach
    void clear()
    {
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.remove();
    }

    private static ResetPasswordBody resetBody()
    {
        ResetPasswordBody body = new ResetPasswordBody();
        body.setEmail(EMAIL);
        body.setCode("123456");
        body.setPassword("NewPass123");
        body.setConfirmPassword("NewPass123");
        return body;
    }

    private record LoginServiceMocks(SysLoginService service, EmailVerificationService email, RemoteUserService users,
            TokenService tokens, SysPasswordService passwords)
    {
    }

    private static LoginServiceMocks loginService()
    {
        EmailVerificationService email = mock(EmailVerificationService.class);
        when(email.normalizeEmail(any())).thenAnswer(a -> a.getArgument(0));
        RemoteUserService users = mock(RemoteUserService.class);
        TokenService tokens = mock(TokenService.class);
        SysPasswordService passwords = mock(SysPasswordService.class);
        SysLoginService service = new SysLoginService();
        ReflectionTestUtils.setField(service, "emailVerificationService", email);
        ReflectionTestUtils.setField(service, "remoteUserService", users);
        ReflectionTestUtils.setField(service, "tokenService", tokens);
        ReflectionTestUtils.setField(service, "passwordService", passwords);
        ReflectionTestUtils.setField(service, "recordLogService", mock(SysRecordLogService.class));
        ReflectionTestUtils.setField(service, "redisService", mock(RedisService.class));
        return new LoginServiceMocks(service, email, users, tokens, passwords);
    }

    @Test
    void resetPasswordChecksCodeBeforeRevealingWhetherEmailIsRegistered()
    {
        LoginServiceMocks m = loginService();
        doThrow(new ServiceException("邮箱验证码不正确")).when(m.email()).verifyAndConsume(anyString(), anyString(), anyString());

        ServiceException e = assertThrows(ServiceException.class, () -> m.service().resetPassword(resetBody()));

        assertEquals("邮箱验证码不正确", e.getMessage(), "无验证码时不能得到\"邮箱未绑定账号\"这类回答");
        verify(m.users(), never()).getUserByEmail(anyString(), anyString());
    }

    @Test
    void resetPasswordKicksAllSessionsAndClearsLock()
    {
        LoginServiceMocks m = loginService();
        SysUser user = new SysUser();
        user.setUserId(42L);
        user.setUserName("alice");
        when(m.users().getUserByEmail(eq(EMAIL), anyString())).thenReturn(R.ok(user));
        when(m.users().resetPasswordByEmail(eq(42L), eq(EMAIL), anyString(), anyString())).thenReturn(R.ok(true));
        when(m.tokens().delLoginUserByUserId(42L)).thenReturn(2);

        m.service().resetPassword(resetBody());

        verify(m.tokens()).delLoginUserByUserId(42L);
        verify(m.passwords()).clearLoginRecordCache("alice");
    }

    @Test
    void changePasswordUsesOnlyTheOldPasswordAndRevokesExistingSessionsAfterSaving()
    {
        SecurityContextHolder.setUserId("42");
        ISysUserService users = mock(ISysUserService.class);
        TokenService tokens = mock(TokenService.class);
        RedisService redis = mock(RedisService.class);
        SysProfileController controller = new SysProfileController();
        ReflectionTestUtils.setField(controller, "userService", users);
        ReflectionTestUtils.setField(controller, "tokenService", tokens);
        ReflectionTestUtils.setField(controller, "redisService", redis);

        SysUser user = new SysUser(42L);
        user.setUserName("alice");
        user.setEmail(EMAIL);
        user.setEmailVerified("1");
        user.setPassword(SecurityUtils.encryptPassword("OldPass123"));
        when(users.selectUserById(42L)).thenReturn(user);
        when(users.changeUserPwd(eq(42L), eq(user.getPassword()), anyString())).thenReturn(1);
        ProfilePasswordRequest request = new ProfilePasswordRequest();
        request.setOldPassword("WrongPass123");
        request.setNewPassword("NewPass123");
        request.setConfirmPassword("NewPass123");

        assertFalse(controller.updatePwd(request).isSuccess());
        verify(redis).increment(CacheConstants.PWD_ERR_CNT_KEY + "alice", CacheConstants.PASSWORD_LOCK_TIME, TimeUnit.MINUTES);
        verify(users, never()).changeUserPwd(anyLong(), anyString(), anyString());

        request.setOldPassword("OldPass123");
        assertTrue(controller.updatePwd(request).isSuccess());

        ArgumentCaptor<String> newHash = ArgumentCaptor.forClass(String.class);
        var order = inOrder(users, tokens);
        order.verify(users).changeUserPwd(eq(42L), eq(user.getPassword()), newHash.capture());
        order.verify(tokens).delLoginUserByUserId(42L);
        assertTrue(SecurityUtils.matchesPassword("NewPass123", newHash.getValue()));
        verify(tokens, never()).setLoginUser(any());
    }

    @Test
    void signInRevokesTheNewTokenWhenThePasswordChangedDuringVerification()
    {
        ControllerMocks m = controller();
        SysLoginService login = mock(SysLoginService.class);
        TokenService tokens = mock(TokenService.class);
        ReflectionTestUtils.setField(m.controller(), "sysLoginService", login);
        ReflectionTestUtils.setField(m.controller(), "tokenService", tokens);
        LoginUser verified = session(42L);
        LoginUser current = session(42L);
        SysUser verifiedUser = new SysUser(42L);
        verifiedUser.setPassword("previous hash");
        verified.setSysUser(verifiedUser);
        SysUser currentUser = new SysUser(42L);
        currentUser.setPassword("new hash");
        current.setSysUser(currentUser);
        when(login.login("alice", "OldPass123")).thenReturn(verified);
        when(tokens.createToken(verified)).thenReturn(Map.of("access_token", "newly-issued-token"));
        when(m.users().getUserInfoById(eq(42L), anyString())).thenReturn(R.ok(current));
        LoginBody form = new LoginBody();
        form.setUsername("alice");
        form.setPassword("OldPass123");

        assertTrue(R.isError(m.controller().login(form)));
        verify(tokens).delLoginUser("newly-issued-token");
    }

    @Test
    void delLoginUserByUserIdRemovesOnlyThatUsersSessions()
    {
        RedisService redis = mock(RedisService.class);
        ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        TokenService tokenService = new TokenService();
        ReflectionTestUtils.setField(tokenService, "redisService", redis);
        ReflectionTestUtils.setField(tokenService, "eventPublisher", events);
        String k1 = CacheConstants.LOGIN_TOKEN_KEY + "a";
        String k2 = CacheConstants.LOGIN_TOKEN_KEY + "b";
        String k3 = CacheConstants.LOGIN_TOKEN_KEY + "c";
        when(redis.keys(CacheConstants.LOGIN_TOKEN_KEY + "*")).thenReturn(List.of(k1, k2, k3));
        doAnswer(invocation -> {
            BiConsumer<String, LoginUser> visit = invocation.getArgument(2);
            visit.accept(k1, session(42L));
            visit.accept(k2, session(7L));
            visit.accept(k3, session(42L));
            return null;
        }).when(redis).forEachCacheObject(eq(List.of(k1, k2, k3)), eq(LoginUser.class), any());
        when(redis.deleteObject(anyString())).thenReturn(true);

        assertEquals(2, tokenService.delLoginUserByUserId(42L));
        verify(redis).deleteObject(k1);
        verify(redis).deleteObject(k3);
        verify(redis, never()).deleteObject(k2);
        verify(events).publishEvent(new LoginSessionsRevoked(42L, Set.of("a", "c")));
    }

    @Test
    void revocationClosesOnlyMatchingChatAndGameConnections() throws Exception
    {
        WebSocketSession oldChat = webSocket("old-chat", ImWebSocketAttributes.USER_KEY, "old-credential");
        WebSocketSession currentChat = webSocket("current-chat", ImWebSocketAttributes.USER_KEY, "new-credential");
        WebSocketSession oldGame = webSocket("old-game", GameWebSocketAttributes.USER_KEY, "old-credential");
        WebSocketSession currentGame = webSocket("current-game", GameWebSocketAttributes.USER_KEY, "new-credential");
        ImSessionRegistry chat = new ImSessionRegistry(new ObjectMapper());
        GameSessionRegistry game = new GameSessionRegistry(new ObjectMapper());
        chat.add(42L, oldChat);
        chat.add(42L, currentChat);
        game.add(42L, oldGame);
        game.add(42L, currentGame);

        LoginSessionsRevoked event = new LoginSessionsRevoked(42L, Set.of("old-credential"));
        chat.closeRevokedSessions(event);
        game.closeRevokedSessions(event);

        CloseStatus expired = new CloseStatus(4003, "登录已失效");
        verify(oldChat).close(expired);
        verify(oldGame).close(expired);
        verify(currentChat, never()).close(any(CloseStatus.class));
        verify(currentGame, never()).close(any(CloseStatus.class));
    }

    private static WebSocketSession webSocket(String id, String userKeyAttribute, String userKey)
    {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.getAttributes()).thenReturn(Map.of(userKeyAttribute, userKey));
        when(session.isOpen()).thenReturn(true);
        return session;
    }

    @Test
    void sessionAliveFollowsRedisSessionKey()
    {
        RedisService redis = mock(RedisService.class);
        TokenService tokenService = new TokenService();
        ReflectionTestUtils.setField(tokenService, "redisService", redis);
        when(redis.hasKey(CacheConstants.LOGIN_TOKEN_KEY + "live")).thenReturn(true);

        assertTrue(tokenService.isSessionAlive("live"));
        assertFalse(tokenService.isSessionAlive("kicked"));
        assertFalse(tokenService.isSessionAlive(null));
    }

    @Test
    void renewalHeaderOnlyFollowsAConfirmedRefreshOfTheCurrentSession()
    {
        RedisService redis = mock(RedisService.class);
        TokenService tokens = new TokenService();
        ReflectionTestUtils.setField(tokens, "redisService", redis);
        LoginUser user = session(42L);
        user.setToken("test-session");
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        AuthenticatedRequest.set(request, new AuthenticatedRequest("fixture", null, user));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));
        user.setExpireTime(System.currentTimeMillis() + 121 * 60000L);
        tokens.verifyToken(user);
        assertNull(response.getHeader("X-LXQ-Session-Minutes"));
        user.setExpireTime(System.currentTimeMillis() + 120 * 60000L);
        when(redis.setCacheObjectIfPresent("login_tokens:test-session", user, 720, TimeUnit.MINUTES))
                .thenReturn(false, true);
        tokens.verifyToken(user);
        assertNull(response.getHeader("X-LXQ-Session-Minutes"));
        user.setExpireTime(System.currentTimeMillis() + 119 * 60000L);
        tokens.verifyToken(user);
        assertEquals("720", response.getHeader("X-LXQ-Session-Minutes"));
    }

    @Test
    void refreshingAnExistingSessionCannotRecreateARevokedToken()
    {
        RedisService redis = mock(RedisService.class);
        TokenService tokenService = new TokenService();
        ReflectionTestUtils.setField(tokenService, "redisService", redis);
        LoginUser user = session(42L);
        user.setToken("revoked");
        String key = CacheConstants.LOGIN_TOKEN_KEY + "revoked";

        tokenService.refreshToken(user);

        verify(redis).setCacheObjectIfPresent(key, user, CacheConstants.EXPIRATION, TimeUnit.MINUTES);
        verify(redis, never()).setCacheObject(eq(key), any(), anyLong(), eq(TimeUnit.MINUTES));
        assertFalse(tokenService.isSessionAlive("revoked"));
    }

    private static LoginUser session(Long userId)
    {
        LoginUser user = new LoginUser();
        user.setUserid(userId);
        return user;
    }

    // ============ 注册预检 ============

    private record ControllerMocks(TokenController controller, RemoteUserService users, RedisService redis)
    {
    }

    private static ControllerMocks controller()
    {
        TokenController controller = new TokenController();
        RemoteUserService users = mock(RemoteUserService.class);
        RedisService redis = mock(RedisService.class);
        ReflectionTestUtils.setField(controller, "remoteUserService", users);
        ReflectionTestUtils.setField(controller, "redisService", redis);
        return new ControllerMocks(controller, users, redis);
    }

    @Test
    void availabilityNoLongerAnswersForEmailOrPhone()
    {
        ControllerMocks m = controller();
        RegisterBody body = new RegisterBody();
        body.setEmail(EMAIL);
        body.setPhone("13800000000");

        R<Map<String, Boolean>> result = m.controller().registerAvailability(body);

        assertTrue(result.getData().isEmpty(), result.getData().toString());
        verify(m.users(), never()).checkRegisterAvailability(any(), anyString());
    }

    @Test
    void availabilityProbesOnlyUsernameAndFiltersResponse()
    {
        ControllerMocks m = controller();
        when(m.redis().increment(anyString(), anyLong(), any(TimeUnit.class))).thenReturn(1L);
        when(m.users().checkRegisterAvailability(any(), anyString()))
                .thenReturn(R.ok(Map.of("username", false, "email", false)));
        RegisterBody body = new RegisterBody();
        body.setUsername("alice");
        body.setEmail(EMAIL);

        R<Map<String, Boolean>> result = m.controller().registerAvailability(body);

        assertEquals(Map.of("username", false), result.getData());
        ArgumentCaptor<SysUser> probe = ArgumentCaptor.forClass(SysUser.class);
        verify(m.users()).checkRegisterAvailability(probe.capture(), anyString());
        assertEquals("alice", probe.getValue().getUserName());
        assertNull(probe.getValue().getEmail(), "邮箱不得进入下游探测");
    }

    @Test
    void availabilityIsRateLimited()
    {
        ControllerMocks m = controller();
        when(m.redis().increment(anyString(), anyLong(), any(TimeUnit.class))).thenReturn(31L);
        RegisterBody body = new RegisterBody();
        body.setUsername("alice");

        R<Map<String, Boolean>> result = m.controller().registerAvailability(body);

        assertTrue(R.isError(result));
        verify(m.users(), never()).checkRegisterAvailability(any(), anyString());
    }
}
