package com.lxq.auth.controller;

import com.lxq.auth.controller.LoginSessionController.DeviceSession;
import com.lxq.auth.service.SysRecordLogService;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.context.SecurityContextHolder;
import com.lxq.common.core.domain.R;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.auth.AuthenticatedRequest;
import com.lxq.common.security.auth.LoginDevice;
import com.lxq.common.security.auth.LoginSessionsRevoked;
import com.lxq.common.security.service.TokenService;
import com.lxq.common.security.service.DeviceGrants;
import com.lxq.common.core.utils.JwtUtils;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 手机会话 30 天、网页 12 小时，以及本人的登录设备管理。 */
class LoginSessionTest
{
    private static final long ALICE = 42L;
    private static final long APP_MINUTES = 43200L;
    private static final String CHROME = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/140.0 Safari/537.36";

    private final RedisService redis = mock(RedisService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final SysRecordLogService logs = mock(SysRecordLogService.class);
    private final TokenService tokens = new TokenService();
    private final LoginSessionController controller = new LoginSessionController(tokens, logs);
    private final Map<String, LoginUser> stored = new LinkedHashMap<>();
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @BeforeEach
    void setUp()
    {
        ReflectionTestUtils.setField(tokens, "redisService", redis);
        ReflectionTestUtils.setField(tokens, "eventPublisher", events);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));
        when(redis.keys(CacheConstants.LOGIN_TOKEN_KEY + "*")).thenReturn(Set.of("ignored"));
        doAnswer(invocation -> {
            BiConsumer<String, LoginUser> visit = invocation.getArgument(2);
            List.copyOf(stored.entrySet()).forEach(entry -> visit.accept(CacheConstants.LOGIN_TOKEN_KEY + entry.getKey(), entry.getValue()));
            return null;
        }).when(redis).forEachCacheObject(any(), eq(LoginUser.class), any());
        when(redis.deleteObject(anyString())).thenAnswer(invocation ->
                stored.remove(invocation.<String>getArgument(0).substring(CacheConstants.LOGIN_TOKEN_KEY.length())) != null);
        SecurityContextHolder.setUserId(String.valueOf(ALICE));
        SecurityContextHolder.setUserName("alice");
        SecurityContextHolder.setUserKey("current");
    }

    @AfterEach
    void tearDown()
    {
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.remove();
    }

    @Test
    @SuppressWarnings("unchecked")
    void deviceGrantAndAccessTokenHaveIndependentLifetimes()
    {
        StringRedisTemplate strings = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(strings.opsForValue()).thenReturn(values);
        ReflectionTestUtils.setField(tokens, "grants", new DeviceGrants(strings));
        request.addHeader(LoginDevice.CLIENT_HEADER, "app");
        request.addHeader("X-LXQ-Device-Session", "v1");
        LoginUser app = account();
        var result = tokens.createToken(app);
        assertThat(result).containsOnlyKeys("expires_in", "access_token").containsEntry("expires_in", 720L);
        var claims = JwtUtils.parseToken((String) result.get("access_token"));
        assertThat(claims.get("device")).isEqualTo(app.getToken());
        assertThat(claims.getExpiration().getTime()).isBetween(System.currentTimeMillis() + 43190000,
                System.currentTimeMillis() + 43200000);
        assertThat(app.getExpireTime() - app.getSignInTime()).isEqualTo(TimeUnit.DAYS.toMillis(180));
        verify(redis).setCacheObject(anyString(), eq(app), eq(259200L), eq(TimeUnit.MINUTES));
        verify(values).set(anyString(), anyString(), eq(DeviceGrants.LIFETIME));
        assertThat(response.getHeader("Set-Cookie")).contains("__Host-lxq-device-", "HttpOnly", "Secure",
                "SameSite=Strict", "Path=/", "Max-Age=15552000");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        app.setExpireTime(System.currentTimeMillis() + 1);
        tokens.verifyToken(app);
        verify(redis, never()).setCacheObjectIfPresent(anyString(), any(), anyLong(), any());
        // 登录已撤销时，即使请求在撤销前读到了账号也不能恢复。
        assertThat(tokens.renewDevice(app)).isNull();
        when(redis.setCacheObjectIfPresent(anyString(), any(), anyLong(), any())).thenReturn(true);
        assertThat(tokens.renewDevice(app)).containsEntry("expires_in", 720L);
        assertThat(response.getHeader("X-LXQ-Session-Minutes")).isNull();
    }

    // ============ 会话期限 ============

    @Test
    void appSignInLastsThirtyDaysAndBrowserKeepsTwelveHours()
    {
        request.addHeader("User-Agent", CHROME);
        LoginUser web = account();
        assertThat(tokens.createToken(web)).containsEntry("expires_in", 720L);
        verify(redis).setCacheObject(anyString(), eq(web), eq(720L), eq(TimeUnit.MINUTES));
        assertThat(web.isAppSession()).isFalse();
        assertThat(web.getDeviceName()).isEqualTo("Chrome · Windows");

        request.addHeader(LoginDevice.CLIENT_HEADER, "app");
        request.addHeader(LoginDevice.DEVICE_HEADER, URLEncoder.encode("小米 15", StandardCharsets.UTF_8));
        LoginUser app = account();
        assertThat(tokens.createToken(app)).containsEntry("expires_in", APP_MINUTES);
        verify(redis).setCacheObject(anyString(), eq(app), eq(APP_MINUTES), eq(TimeUnit.MINUTES));
        assertThat(app.isAppSession()).isTrue();
        assertThat(app.getDeviceName()).isEqualTo("小米 15");
        assertThat(app.getExpireTime() - app.getSignInTime()).isEqualTo(TimeUnit.DAYS.toMillis(30));
    }

    @Test
    void appSessionRenewsOncePerDayAndKeepsItsOwnLifetime()
    {
        LoginUser app = account();
        app.setToken("current");
        app.setAppSession(true);
        app.setSignInTime(1L);
        AuthenticatedRequest.set(request, new AuthenticatedRequest("fixture", null, app));
        when(redis.setCacheObjectIfPresent(anyString(), any(), anyLong(), any())).thenReturn(true);

        app.setExpireTime(System.currentTimeMillis() + TimeUnit.DAYS.toMillis(30) - TimeUnit.HOURS.toMillis(23));
        tokens.verifyToken(app);
        verify(redis, never()).setCacheObjectIfPresent(anyString(), any(), anyLong(), any());

        app.setExpireTime(System.currentTimeMillis() + TimeUnit.DAYS.toMillis(30) - TimeUnit.HOURS.toMillis(25));
        tokens.verifyToken(app);
        verify(redis).setCacheObjectIfPresent("login_tokens:current", app, APP_MINUTES, TimeUnit.MINUTES);
        assertThat(response.getHeader("X-LXQ-Session-Minutes")).isEqualTo("43200");
        assertThat(app.getSignInTime()).isEqualTo(1L);
    }

    @Test
    void deviceNamesAreCleanedAndNeverTrustTheClient()
    {
        assertThat(LoginDevice.of(null).app()).isFalse();
        assertThat(device("web", "%E5%B0%8F", "").app()).isFalse();
        assertThat(device("app", "%", "").name()).isEqualTo("手机 App");
        assertThat(device("app", null, "").name()).isEqualTo("手机 App");
        assertThat(device("app", "a%0Ab%E2%80%AEc", "").name()).isEqualTo("abc");
        assertThat(device("app", "x".repeat(80), "").name()).hasSize(40);
        assertThat(device(null, null, "Mozilla/5.0 (Linux; Android 15) Chrome/140.0 YunmenhuApp/1.9").name())
                .isEqualTo("云门户 App · Android");
        assertThat(device(null, null, "Mozilla/5.0 (iPhone; CPU iPhone OS 19) Safari/604.1").name()).isEqualTo("Safari · iPhone");
        assertThat(device(null, null, "curl/8.0").name()).isEqualTo("未知设备");
    }

    // ============ 登录设备 ============

    @Test
    void listShowsOnlyMyDevicesWithTheCurrentOneFirst()
    {
        store("phone", ALICE, true, "小米 15", 3000L);
        store("current", ALICE, false, "Chrome · Windows", 1000L);
        store("other", 7L, false, "别人的设备", 9000L);
        LoginUser legacy = store("legacy", ALICE, false, null, 2000L);
        legacy.setSignInTime(null);

        List<DeviceSession> devices = controller.sessions().getData();

        assertThat(devices).extracting(DeviceSession::deviceName).containsExactly("Chrome · Windows", "小米 15", "未知设备");
        assertThat(devices).extracting(DeviceSession::current).containsExactly(true, false, false);
        assertThat(devices.get(2).signInTime()).isEqualTo(2000L);
        // 会话标识不能直接返回给客户端
        assertThat(devices).extracting(DeviceSession::id).allMatch(id -> id.matches("[0-9a-f]{32}"));
    }

    @Test
    void revokingADeviceClosesOnlyItsConnections()
    {
        store("current", ALICE, false, "Chrome", 1000L);
        store("phone", ALICE, true, "小米 15", 2000L);
        String phone = controller.sessions().getData().get(1).id();

        assertThat(R.isSuccess(controller.revoke(phone))).isTrue();

        assertThat(stored).containsOnlyKeys("current");
        verify(events).publishEvent(new LoginSessionsRevoked(ALICE, Set.of("phone")));
        assertThat(controller.revoke(phone).getMsg()).contains("已退出");
    }

    @Test
    void cannotRevokeTheCurrentOrAnotherUsersDevice()
    {
        store("current", ALICE, false, "Chrome", 1000L);
        store("other", 7L, true, "别人的手机", 2000L);
        String current = controller.sessions().getData().get(0).id();
        SecurityContextHolder.setUserId("7");
        String foreign = controller.sessions().getData().get(0).id();
        SecurityContextHolder.setUserId(String.valueOf(ALICE));

        assertThat(controller.revoke(current).getMsg()).contains("退出登录");
        assertThat(R.isError(controller.revoke(foreign))).isTrue();
        assertThat(stored).containsOnlyKeys("current", "other");
        verifyNoInteractions(events, logs);
    }

    @Test
    void revokingOthersKeepsTheCurrentDevice()
    {
        store("current", ALICE, false, "Chrome", 1000L);
        store("phone", ALICE, true, "小米 15", 2000L);
        store("tablet", ALICE, true, "平板", 2000L);
        store("other", 7L, true, "别人的手机", 2000L);

        assertThat(controller.revokeOthers().getData()).isEqualTo(2);

        assertThat(stored).containsOnlyKeys("current", "other");
        verify(events).publishEvent(new LoginSessionsRevoked(ALICE, Set.of("phone", "tablet")));
    }

    private static LoginDevice device(String client, String name, String agent)
    {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (client != null) request.addHeader(LoginDevice.CLIENT_HEADER, client);
        if (name != null) request.addHeader(LoginDevice.DEVICE_HEADER, name);
        request.addHeader("User-Agent", agent);
        return LoginDevice.of(request);
    }

    private LoginUser store(String key, long userId, boolean app, String name, long renewedAt)
    {
        LoginUser user = new LoginUser();
        user.setToken(key);
        user.setUserid(userId);
        user.setAppSession(app);
        user.setDeviceName(name);
        user.setSignInTime(renewedAt);
        user.setLoginTime(renewedAt);
        user.setExpireTime(renewedAt + 1);
        stored.put(key, user);
        return user;
    }

    private static LoginUser account()
    {
        SysUser user = new SysUser();
        user.setUserId(ALICE);
        user.setUserName("alice");
        LoginUser login = new LoginUser();
        login.setSysUser(user);
        return login;
    }
}
