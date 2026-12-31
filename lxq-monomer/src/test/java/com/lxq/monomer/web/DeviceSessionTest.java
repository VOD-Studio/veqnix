package com.lxq.monomer.web;

import com.lxq.cloud.module.im.service.ImOnlineService;
import com.lxq.cloud.module.im.service.ImOnlineService.Change;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.service.DeviceGrants;
import com.lxq.common.security.service.TokenService;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.service.ISysPermissionService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 仅指向隔离的本机测试 Redis。验证实际 Lua、序列化与 Spring Data 批量读取。 */
@EnabledIfEnvironmentVariable(named = "LXQ_TEST_REDIS_PORT", matches = "[0-9]+")
class DeviceSessionTest
{
    private LettuceConnectionFactory factory;
    private StringRedisTemplate strings;

    @BeforeEach
    void connect()
    {
        factory = new LettuceConnectionFactory("127.0.0.1", Integer.parseInt(System.getenv("LXQ_TEST_REDIS_PORT")));
        factory.afterPropertiesSet();
        strings = new StringRedisTemplate(factory);
    }

    @AfterEach
    void close()
    {
        RequestContextHolder.resetRequestAttributes();
        factory.destroy();
    }

    @Test
    void lastForegroundConnectionAndStaleDevices()
    {
        var online = new ImOnlineService(strings);
        long id = ThreadLocalRandom.current().nextLong(10000000, Long.MAX_VALUE);
        String key = "im:connections:" + id;
        assertThat(online.heartbeat(id, "mobile", true)).isEqualTo(Change.ONLINE);
        assertThat(online.heartbeat(id, "desktop", true)).isEqualTo(Change.NONE);
        assertThat(online.heartbeat(id, "mobile", false)).isEqualTo(Change.NONE);
        double deadline = strings.opsForZSet().score(key + ":front", "mobile");
        assertThat(deadline).isLessThanOrEqualTo(System.currentTimeMillis() + 60000d);
        online.heartbeat(id, "mobile", false);
        assertThat(strings.opsForZSet().score(key + ":front", "mobile")).isEqualTo(deadline);
        strings.opsForZSet().add(key + ":front", "mobile", 1);
        assertThat(online.isOnline(id)).isTrue();
        assertThat(online.check(id)).isEqualTo(Change.NONE);
        strings.opsForZSet().add(key + ":front", "desktop", 1);
        assertThat(online.check(id)).isEqualTo(Change.AWAY);
        assertThat(online.disconnect(id, "desktop")).isEqualTo(Change.NONE);
        assertThat(online.heartbeat(id, "mobile", false)).isEqualTo(Change.NONE);
        assertThat(online.isOnline(id)).isFalse();
        assertThat(online.awayUserIds(List.of(id), Set.of())).containsExactly(id);
        assertThat(online.heartbeat(id, "mobile", true)).isEqualTo(Change.ONLINE);
        assertThat(online.onlineUserIds()).contains(id);
        strings.opsForZSet().add(key, "dead", 1);
        assertThat(online.disconnect(id, "mobile")).isEqualTo(Change.OFFLINE);
        assertThat(online.isOnline(id)).isFalse();
        assertThat(online.awayUserIds(List.of(id), Set.of())).isEmpty();
    }

    @Test
    void refreshRequiresDeviceCookieAndNonRevokedLogin()
    {
        var redis = mock(RedisService.class);
        var permissions = mock(ISysPermissionService.class);
        var tokens = new TokenService();
        var grants = new DeviceGrants(strings);
        ReflectionTestUtils.setField(tokens, "redisService", redis);
        ReflectionTestUtils.setField(tokens, "grants", grants);
        var controller = new DeviceSessionController(grants, tokens, redis, permissions);
        var req = new MockHttpServletRequest();
        var res = new MockHttpServletResponse();
        req.addHeader("X-LXQ-Client", "app");
        req.addHeader("X-LXQ-Device-Session", "v1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req, res));
        var login = new LoginUser();
        var account = new SysUser();
        account.setUserId(100L);
        account.setUserName("test");
        login.setSysUser(account);
        tokens.createToken(login);
        String id = login.getToken();
        String name = "__Host-lxq-device-" + id;
        Cookie original = res.getCookie(name);
        assertThat(original).isNotNull();
        when(redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + id)).thenReturn(login);
        when(permissions.loadLoginPermissions(login)).thenReturn(true);
        when(redis.setCacheObjectIfPresent(anyString(), eq(login), anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
        assertThat(controller.renew(id, req, res).getStatusCode().value()).isEqualTo(401);
        req.setCookies(new Cookie(name, "invalid"));
        assertThat(controller.renew(id, req, res).getStatusCode().value()).isEqualTo(401);
        req.setCookies(original);
        var renewed = new MockHttpServletResponse();
        assertThat(controller.renew(id, req, renewed).getStatusCode().value()).isEqualTo(200);
        Cookie rotated = renewed.getCookie(name);
        assertThat(rotated.getValue()).isNotEqualTo(original.getValue());
        req.setCookies(rotated);
        when(redis.getCacheObject(CacheConstants.LOGIN_TOKEN_KEY + id)).thenReturn(null);
        assertThat(controller.renew(id, req, res).getStatusCode().value()).isEqualTo(401);
        assertThat(grants.rotate(req, res, id)).isFalse();
    }
}
