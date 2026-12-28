package com.lxq.auth.social;

import com.lxq.auth.service.SysLoginService;
import com.lxq.auth.service.SysPasswordService;
import com.lxq.auth.service.SysRecordLogService;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.context.SecurityContextHolder;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.service.TokenService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.RemoteUserService;
import com.lxq.system.api.SocialAccountService;
import com.lxq.system.api.domain.SocialIdentity;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import com.lxq.system.mapper.SysUserSocialMapper;
import com.lxq.system.service.impl.SysUserSocialService;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import jakarta.servlet.http.Cookie;
import com.alibaba.fastjson2.JSON;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SocialLoginServiceSecurityTest
{
    private static final String ORIGIN = "https://portal.example.org";
    // RFC 7636 Appendix B
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private MockMvc mvc;
    private static final Long USER = 91L;
    private static final String CLIENT_ID = "100000001";
    private static final SocialIdentity QQ = new SocialIdentity("qq", CLIENT_ID, "qq-subject", "昵称", "", "2");

    private static final SocialIdentity GOOGLE = new SocialIdentity("google", "google-client", "subject", "昵称", "", "2");
    private final SocialProvider google = mock(SocialProvider.class);
    private final RedisService redis = mock(RedisService.class);
    private final SocialAccountService accounts = mock(SocialAccountService.class);
    private final RemoteUserService users = mock(RemoteUserService.class);
    private final SocialProvider provider = mock(SocialProvider.class);
    private final SysPasswordService passwords = mock(SysPasswordService.class);
    private final TokenService tokens = mock(TokenService.class);
    private final Map<String, Object> cache = new HashMap<>();
    private final LoginUser initiating = new LoginUser();
    private SocialLoginService login;

    @BeforeEach
    void setUp()
    {
        when(google.id()).thenReturn("google");
        when(google.clientId()).thenReturn(GOOGLE.clientId());
        when(google.displayName()).thenReturn("Google");
        when(google.available()).thenReturn(true);
        when(google.authorizationUrl(anyString())).thenAnswer(args -> args.getArgument(0));
        when(google.exchange("code")).thenReturn(GOOGLE);
        when(provider.id()).thenReturn("qq");
        when(provider.clientId()).thenReturn(CLIENT_ID);
        when(provider.displayName()).thenReturn("QQ");
        when(provider.available()).thenReturn(true);
        when(provider.authorizationUrl(anyString())).thenAnswer(args -> args.getArgument(0));
        when(provider.exchange("authorization-code")).thenReturn(QQ);
        doAnswer(args -> {
            cache.put(args.getArgument(0), args.getArgument(1));
            return null;
        }).when(redis).setCacheObject(anyString(), any(), anyLong(), eq(TimeUnit.SECONDS));
        when(redis.getCacheObject(anyString())).thenAnswer(args -> cache.get(args.getArgument(0)));
        when(redis.getAndDeleteCacheObject(anyString())).thenAnswer(args -> cache.remove(args.getArgument(0)));
        SysUser user = new SysUser();
        user.setUserId(USER);
        user.setUserName("account");
        user.setStatus("0");
        user.setDelFlag("0");
        initiating.setUserid(USER);
        initiating.setToken("existing-session-key");
        initiating.setSysUser(user);
        when(users.getUserInfoById(USER, SecurityConstants.INNER)).thenReturn(R.ok(initiating));
        when(tokens.isSessionAlive(initiating.getToken())).thenReturn(true);
        when(tokens.createToken(initiating)).thenReturn(Map.of("access_token", "active-session"));
        login = new SocialLoginService(List.of(provider, google), redis, accounts, users, mock(SysLoginService.class),
                passwords, mock(SysRecordLogService.class), tokens);
        when(google.portalOrigin()).thenReturn(ORIGIN);
        when(google.redirectUri()).thenReturn(ORIGIN + "/screen-api/auth/social/google/callback");
        when(provider.portalOrigin()).thenReturn(ORIGIN);
        when(provider.redirectUri()).thenReturn(ORIGIN + "/screen-api/auth/qq/callback");
        mvc = MockMvcBuilders.standaloneSetup(new SocialAuthController(login)).build();
    }

    private String appStart(String mode, String id) throws Exception
    {
        var result = mvc.perform(post("/social/app/" + mode).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content(JSON.toJSONString(Map.of(
                        "provider", id, "challenge", CHALLENGE, "redirect", "/forum", "password", "Valid-1234"))))
                .andReturn().getResponse();
        assertEquals(200, result.getStatus());
        return JSON.parseObject(result.getContentAsString()).getJSONObject("data").getString("transaction");
    }

    private String authorize(String transaction, String id, String code) throws Exception
    {
        var start = mvc.perform(get("/social/app/start").param("transaction", transaction))
                .andReturn().getResponse();
        Cookie browser = start.getCookie("__Host-lxq_app_state");
        assertTrue(start.getCookie("lxq_social_state") == null);
        assertNotNull(browser);
        assertTrue(browser.isHttpOnly() && browser.getSecure());
        var callback = mvc.perform(get("qq".equals(id) ? "/qq/callback" : "/social/google/callback")
                .cookie(browser).param("state", start.getRedirectedUrl()).param("code", code))
                .andReturn().getResponse();
        assertNull(callback.getCookie("lxq_social_session"));
        assertEquals("no-store", callback.getHeader("Cache-Control"));
        String link = callback.getRedirectedUrl();
        assertTrue(link.startsWith(ORIGIN + "/app/oauth/callback#code=") && link.endsWith("&transaction=" + transaction));
        return link.substring(link.indexOf('=') + 1, link.indexOf('&'));
    }

    @Test
    void androidBindingUsesOneQqMethodAndBlocksAnotherWebBinding()
    {
        var mobile = mock(QqAndroidProvider.class);
        when(mobile.id()).thenReturn("qqandroid");
        when(mobile.clientId()).thenReturn("88888888");
        when(mobile.available()).thenReturn(true);
        when(accounts.hasProvider(USER, "qqandroid", "88888888")).thenReturn(true);
        var service = new SocialLoginService(List.of(mobile, provider), redis, accounts, users,
                mock(SysLoginService.class), passwords, mock(SysRecordLogService.class), tokens);
        assertEquals(false, service.methods(initiating).get("canUnbindQq"));
        initiating.getSysUser().setPassword(SecurityUtils.encryptPassword("Valid-1234"));
        var methods = service.methods(initiating);
        assertEquals("android", methods.get("qqLegacyChannel"));
        assertEquals(true, methods.get("qqBound"));
        assertEquals(true, methods.get("canUnbindQq"));
        assertFalse(methods.containsKey("qqandroidBound"));
        assertFalse(methods.containsKey("canUnbindQqandroid"));
        assertThrows(ServiceException.class, () -> service.startBind(provider, initiating, "Valid-1234"));
    }

    @Test
    void mobileQqRequiresProofSupportsNewUserAutoRegisterAndCannotRedeemTwice()
    {
        var nativeQq = mock(QqAndroidProvider.class);
        when(nativeQq.id()).thenReturn("qqandroid");
        when(nativeQq.clientId()).thenReturn("88888888");
        when(nativeQq.portalOrigin()).thenReturn(ORIGIN);
        when(nativeQq.available()).thenReturn(true);
        when(nativeQq.displayName()).thenReturn("手机 QQ");
        var identity = new SocialIdentity("qqandroid", "88888888", QQ.subject(), "手机QQ新用户", "", "2");
        when(nativeQq.verify("test-token")).thenReturn(identity);
        var service = new SocialLoginService(List.of(provider, nativeQq), redis, accounts, users,
                mock(SysLoginService.class), passwords, mock(SysRecordLogService.class), tokens);
        var controller = new SocialAuthController(service);
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.addHeader("Origin", ORIGIN);
        when(accounts.findUserId(QQ)).thenReturn(USER);
        when(accounts.register(eq(identity), any())).thenReturn(USER);
        for (boolean linked : new boolean[]{false, true})
        {
            var start = controller.appLogin("login", Map.of("provider", "qqandroid", "challenge", CHALLENGE), request).getData();
            assertEquals("88888888", start.get("appId"));
            var transaction = start.get("transaction");
            assertThrows(ServiceException.class, () -> service.consumeAppStart(transaction));
            var payload = new HashMap<>(Map.of("provider", "qqandroid", "transaction", transaction,
                    "accessToken", "test-token", "verifier", "x".repeat(43)));
            assertThrows(ServiceException.class, () -> controller.nativeQq(payload, request));
            payload.put("verifier", VERIFIER);
            String code = controller.nativeQq(payload, request).getData().get("code");
            assertThrows(ServiceException.class, () -> controller.nativeQq(payload, request));
            if (linked) when(accounts.findUserId(identity)).thenReturn(USER);
            else when(accounts.findUserId(identity)).thenReturn(null, USER);
            var exchange = Map.of("provider", "qqandroid", "transaction", transaction, "code", code, "verifier", VERIFIER);
            var result = controller.appExchange("login", exchange, request).getData();
            assertEquals("active-session", result.get("access_token"));
            assertEquals(!linked, result.get("firstLogin"));
            assertThrows(ServiceException.class, () -> controller.appExchange("login", exchange, request));
        }
        verify(accounts, times(1)).register(eq(identity), any());
    }

    @Test
    void nativeReceiptUsesOnlyServerUnionAndRejectsStaleScope()
    {
        var web = mock(QqLoginProvider.class);
        var mobile = mock(QqAndroidProvider.class);
        when(web.id()).thenReturn("qq");
        when(mobile.id()).thenReturn("qqandroid");
        when(mobile.clientId()).thenReturn("88888888");
        when(mobile.available()).thenReturn(true);
        var link = new SocialIdentity.QqUnion(CLIENT_ID + ":88888888", "UID_" + "a".repeat(32));
        when(web.unionScope("qqandroid")).thenReturn(link.scope());
        var identity = new SocialIdentity("qqandroid", "88888888", "mobile-open", "", "", "2", link);
        when(mobile.verify("fixture")).thenReturn(identity);
        var service = new SocialLoginService(List.of(web, mobile), redis, accounts, users,
                mock(SysLoginService.class), passwords, mock(SysRecordLogService.class), tokens);
        when(accounts.resolveQqLogin(identity, true)).thenReturn(USER);
        when(accounts.findUserId(identity)).thenReturn(USER);
        when(accounts.hasProvider(USER, "qqunion", link.scope())).thenReturn(true);
        var methods = service.methods(initiating);
        assertEquals(true, methods.get("qqLinked"));
        assertFalse(JSON.toJSONString(methods).contains(link.subject()));
        for (String scenario : List.of("ok", "expired", "disabled"))
        {
            String transaction = service.createAppAuthorization(mobile, Map.of("challenge", CHALLENGE), null);
            String code = service.nativeQqReceipt(mobile, Map.of("transaction", transaction, "verifier", VERIFIER,
                    "accessToken", "fixture", "unionid", "forged", "openid", "forged"));
            var body = Map.of("code", code, "verifier", VERIFIER, "transaction", transaction);
            if (scenario.equals("ok"))
            {
                var result = service.appExchange(mobile, null, body);
                assertEquals("active-session", result.get("access_token"));
                assertFalse(JSON.toJSONString(result).contains(link.subject()));
            }
            if (scenario.equals("expired")) cache.clear();
            if (scenario.equals("disabled")) when(web.unionScope("qqandroid")).thenReturn(null);
            assertThrows(ServiceException.class, () -> service.appExchange(mobile, null, body));
        }
        verify(accounts).resolveQqLogin(identity, true);
        verify(accounts, never()).register(any(), any());
    }

    @Test
    void ticketCannotRepairADeletedBinding()
    {
        var link = new SocialIdentity.QqUnion(CLIENT_ID + ":88888888", "UID_" + "a".repeat(32));
        var identity = new SocialIdentity("qq", CLIENT_ID, "web-open", "", "", "2", link);
        when(provider.exchange("code")).thenReturn(identity);
        when(accounts.resolveQqLogin(identity, false)).thenReturn(USER);
        var start = login.start(provider, "/forum");
        var flow = login.consumeState(provider, start.browser(), start.url());
        var callback = login.accept(provider, "code", flow);
        when(accounts.findUserId(identity)).thenReturn(null);
        assertThrows(ServiceException.class, () -> login.exchange(callback.ticket()));
        verify(accounts).resolveQqLogin(identity, false);
        verify(accounts).findUserId(identity);
        verify(tokens, never()).createToken(any());
    }

    @Test
    void googleAppLoginRequiresTheInitiatingVerifierAndCannotBeReplayed() throws Exception
    {
        String transaction = appStart("login", "google");
        String code = authorize(transaction, "google", "code");
        verify(accounts, never()).register(any(), any());
        when(accounts.register(eq(GOOGLE), any())).thenReturn(USER);
        when(accounts.findUserId(GOOGLE)).thenReturn(null, USER);
        var body = Map.of("provider", "google", "transaction", transaction, "code", code, "verifier", VERIFIER);
        var controller = new SocialAuthController(login);
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.addHeader("Origin", ORIGIN);
        var invalid = new HashMap<>(body);
        invalid.put("verifier", "X".repeat(43));
        assertThrows(ServiceException.class, () -> controller.appExchange("login", invalid, request));
        var result = controller.appExchange("login", body, request).getData();
        assertTrue(result.containsKey("access_token"));
        assertEquals(true, result.get("firstLogin"));
        assertEquals("/forum", result.get("redirect"));
        assertThrows(ServiceException.class, () -> controller.appExchange("login", body, request));
    }

    @Test
    void qqAppBindingChecksAccountAtRedemptionAndNeverSignsIn() throws Exception
    {
        var controller = new SocialAuthController(login);
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.addHeader("Origin", ORIGIN);
        String hash = SecurityUtils.encryptPassword("Valid-1234");
        initiating.getSysUser().setPassword(hash);
        when(accounts.bind(USER, QQ, hash)).thenReturn(true);
        SecurityContextHolder.set(SecurityConstants.LOGIN_USER, initiating);
        try
        {
            String transaction = appStart("bind", "qq");
            verify(passwords).validate(initiating.getSysUser(), "Valid-1234");
            String code = authorize(transaction, "qq", "authorization-code");
            verify(accounts, never()).bind(any(), any(), any());
            var body = Map.of("provider", "qq", "transaction", transaction, "code", code, "verifier", VERIFIER);
            assertThrows(ServiceException.class, () -> controller.appExchange("login", body, request));
            initiating.setUserid(92L);
            assertThrows(ServiceException.class, () -> controller.appExchange("bind", body, request));
            initiating.setUserid(USER);
            initiating.setToken("replacement-session");
            assertThrows(ServiceException.class, () -> controller.appExchange("bind", body, request));
            initiating.setToken("existing-session-key");
            assertEquals(Map.of("status", "bound"), controller.appExchange("bind", body, request).getData());
            assertThrows(ServiceException.class, () -> controller.appExchange("bind", body, request));
            verify(tokens, never()).createToken(any());
        }
        finally
        {
            SecurityContextHolder.remove();
        }
    }

    @Test
    void appStateIsIsolatedFromWebAndReplacedBrowserAndCancellationAreSafe() throws Exception
    {
        var controller = new SocialAuthController(login);
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.addHeader("Origin", ORIGIN);
        String transaction = appStart("login", "google");
        var start = mvc.perform(get("/social/app/start").param("transaction", transaction))
                .andReturn().getResponse();
        var cookie = start.getCookie("__Host-lxq_app_state");
        assertNotNull(cookie);
        assertTrue(cookie.isHttpOnly() && cookie.getSecure());
        assertEquals("Lax", cookie.getAttribute("SameSite"));
        assertTrue(start.getCookie("lxq_social_state") == null);
        var expired = new MockHttpServletResponse();
        controller.appStart(transaction, expired);
        assertEquals("/app/oauth/callback", expired.getRedirectedUrl());
        for (Cookie wrong : List.of(new Cookie("lxq_social_state", cookie.getValue()),
                new Cookie(cookie.getName(), "e".repeat(64))))
        {
            var response = mvc.perform(get("/social/google/callback").cookie(wrong)
                    .param("code", "code").param("state", start.getRedirectedUrl())).andReturn().getResponse();
            assertEquals(ORIGIN + "/app/oauth/callback", response.getRedirectedUrl());
        }
        var cancelled = mvc.perform(get("/social/google/callback").cookie(cookie)
                .param("state", start.getRedirectedUrl())).andReturn().getResponse().getRedirectedUrl();
        String code = cancelled.substring(cancelled.indexOf('=') + 1, cancelled.indexOf('&'));
        var data = Map.of("provider", "google", "transaction", transaction, "code", code, "verifier", VERIFIER);
        assertEquals(Map.of("error", "cancelled"), controller.appExchange("login", data, request).getData());
        verify(google, never()).exchange(anyString());
        verify(tokens, never()).createToken(any());
    }

    @Test
    void appExchangeRejectsProviderTransactionAndOriginMixupsBeforeExpiry() throws Exception
    {
        var controller = new SocialAuthController(login);
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.addHeader("Origin", "https://different.example.org");
        var create = Map.of("provider", "qq", "challenge", CHALLENGE);
        assertThrows(ServiceException.class, () -> controller.appLogin("login", create, request));
        request.removeHeader("Origin");
        assertThrows(ServiceException.class, () -> controller.appLogin("login", create, request));
        request.addHeader("Origin", ORIGIN);
        assertThrows(ServiceException.class, () -> controller.appLogin("bind", create, request));
        String transaction = appStart("login", "qq");
        String code = authorize(transaction, "qq", "authorization-code");
        var body = new HashMap<>(Map.of("provider", "google", "transaction", transaction, "code", code,
                "verifier", VERIFIER));
        assertThrows(ServiceException.class, () -> controller.appExchange("login", body, request));
        body.put("provider", "qq");
        body.put("transaction", "f".repeat(64));
        assertThrows(ServiceException.class, () -> controller.appExchange("login", body, request));
        body.put("transaction", transaction);
        cache.clear(); // 模拟 Redis TTL 到期
        assertThrows(ServiceException.class, () -> controller.appExchange("login", body, request));
        verify(tokens, never()).createToken(any());
        verify(accounts, never()).register(any(), any());
    }

    @Test
    void newQqAccountSignsInWithoutCredentials()
    {
        when(accounts.register(eq(QQ), any())).thenReturn(USER);
        when(accounts.findUserId(QQ)).thenReturn(null, USER);
        SocialLoginService.Start start = login.start(provider, "/forum");
        SocialLoginService.Authorization flow = login.consumeState(provider, start.browser(), start.url());
        assertNull(login.consumeState(provider, start.browser(), start.url()));

        SocialLoginService.Callback callback = login.accept(provider, "authorization-code", flow);
        assertEquals("/social/callback?complete=1", callback.destination());
        Map<String, Object> signedIn = login.exchange(callback.ticket());
        assertEquals("active-session", signedIn.get("access_token"));
        assertEquals(true, signedIn.get("firstLogin"));
        assertEquals("/forum", signedIn.get("redirect"));
        assertThrows(ServiceException.class, () -> login.exchange(callback.ticket()));

        ArgumentCaptor<SysUser> created = ArgumentCaptor.forClass(SysUser.class);
        verify(accounts).register(eq(QQ), created.capture());
        assertNull(created.getValue().getPassword());
        assertTrue(created.getValue().getEmail() == null || created.getValue().getEmail().isBlank());
        assertEquals("昵称", created.getValue().getNickName());
    }

    @Test
    void bindChecksTheInitiatingBrowserAndCurrentPassword()
    {
        SysUser user = initiating.getSysUser();
        String passwordHash = SecurityUtils.encryptPassword("Valid-1234");
        user.setPassword(passwordHash);
        SocialLoginService.Start start = login.startBind(provider, initiating, "Valid-1234");
        verify(passwords).validate(user, "Valid-1234");
        assertNull(login.consumeState(provider, "0".repeat(64), start.url()));
        SocialLoginService.Authorization flow = login.consumeState(provider, start.browser(), start.url());
        when(accounts.bind(USER, QQ, passwordHash)).thenReturn(true);

        SocialLoginService.Callback callback = login.accept(provider, "authorization-code", flow);
        assertNull(callback.ticket());
        assertTrue(callback.destination().endsWith("&qq=bound"));
        assertNull(login.consumeState(provider, start.browser(), start.url()));
        verify(accounts, never()).register(any(), any());
    }

    @Test
    void expiredInitiatingLoginCannotBindAnIdentity()
    {
        SocialLoginService.Start start = login.startBind(provider, initiating, null);
        SocialLoginService.Authorization flow = login.consumeState(provider, start.browser(), start.url());
        when(tokens.isSessionAlive(initiating.getToken())).thenReturn(false);

        assertThrows(ServiceException.class, () -> login.accept(provider, "authorization-code", flow));
        verify(accounts, never()).bind(anyLong(), any(), any());
    }

    @Test
    void retiredPasswordAuthorizationCannotCreateALogin()
    {
        SocialLoginService.Start start = login.startBind(provider, initiating, null);
        cache.replaceAll((key, value) -> key.startsWith("social:state:")
                ? ((String) value).replace("\"intent\":\"BIND\"", "\"intent\":\"REAUTH\"") : value);

        assertNull(login.consumeState(provider, start.browser(), start.url()));
        verify(accounts, never()).register(any(), any());
    }

    @Test
    void verifiedEmailAloneCannotReplaceQqAsASignInMethod()
    {
        SysUser user = initiating.getSysUser();
        user.setEmail("account@example.com");
        user.setEmailVerified("1");
        when(accounts.hasProvider(USER, "qq", CLIENT_ID)).thenReturn(true);
        assertEquals(true, login.methods(initiating).get("emailVerified"));
        assertEquals(false, login.methods(initiating).get("canUnbindQq"));
        assertThrows(ServiceException.class, () -> login.unlinkQq(initiating, null));
        verify(accounts, never()).unlink(anyLong(), anyString(), anyString(), anyString());
    }

    @Test
    void googleBindingUsesBrowserSessionAndOriginalPassword()
    {
        String hash = SecurityUtils.encryptPassword("Valid-1234");
        initiating.getSysUser().setPassword(hash);
        when(accounts.bind(USER, GOOGLE, hash)).thenReturn(true, false);
        for (String result : List.of("bound", "conflict"))
        {
            var start = login.startBind(google, initiating, "Valid-1234");
            assertNull(login.consumeState(provider, start.browser(), start.url()));
            var flow = login.consumeState(google, start.browser(), start.url());
            assertEquals("/me?tab=security&method=google&google=" + result,
                    login.accept(google, "code", flow).destination());
        }
        verify(accounts, times(2)).bind(USER, GOOGLE, hash);
        verify(passwords, times(2)).validate(initiating.getSysUser(), "Valid-1234");
    }

    @Test
    void passwordChangedUnderTheUserLockBlocksGoogleBinding()
    {
        SysUserSocialMapper mapper = mock(SysUserSocialMapper.class);
        when(mapper.lockUser(USER)).thenReturn(initiating.getSysUser());
        login = new SocialLoginService(List.of(google), redis, new SysUserSocialService(mapper, null, null),
                users, mock(SysLoginService.class), passwords, mock(SysRecordLogService.class), tokens);
        initiating.getSysUser().setPassword(SecurityUtils.encryptPassword("Valid-1234"));
        var start = login.startBind(google, initiating, "Valid-1234");
        var flow = login.consumeState(google, start.browser(), start.url());
        initiating.getSysUser().setPassword("changed");
        assertThrows(ServiceException.class, () -> login.accept(google, "code", flow));
        verify(mapper).lockUser(USER);
        verify(mapper, never()).insert(any(), anyLong());
    }

    @Test
    void expiredBindingOnlyReturnsToSecurityForTheOriginalBrowser()
    {
        when(google.portalOrigin()).thenReturn("https://example.org");
        when(google.redirectUri()).thenReturn("https://example.org/auth/social/google/callback");
        var start = login.startBind(google, initiating, null);
        cache.keySet().removeIf(key -> key.startsWith("social:state:"));
        var controller = new SocialAuthController(login);
        var response = new MockHttpServletResponse();
        controller.callback("google", "code", start.url(), "0".repeat(64), null, response);
        assertEquals("https://example.org/social/callback?error=expired", response.getRedirectedUrl());
        response = new MockHttpServletResponse();
        controller.callback("google", "code", start.url(), start.browser(), null, response);
        assertEquals("https://example.org/me?tab=security&method=google&google=expired", response.getRedirectedUrl());
        verify(google, never()).exchange(anyString());
    }

    @Test
    void googleCannotBindAfterSignOut()
    {
        var start = login.startBind(google, initiating, null);
        var flow = login.consumeState(google, start.browser(), start.url());
        when(tokens.isSessionAlive(initiating.getToken())).thenReturn(true, false);
        assertThrows(ServiceException.class, () -> login.accept(google, "code", flow));
        verify(accounts, never()).bind(anyLong(), any(), any());
    }

    @Test
    void googleUnlinkChecksPasswordAndAnyAvailableBindingAllowsPasswordRemoval()
    {
        when(accounts.hasProvider(USER, "google", GOOGLE.clientId())).thenReturn(true);
        assertEquals(false, login.methods(initiating).get("canUnbindGoogle"));
        assertThrows(ServiceException.class, () -> login.unlink("google", initiating, null));
        String hash = SecurityUtils.encryptPassword("Valid-1234");
        initiating.getSysUser().setPassword(hash);
        doThrow(new ServiceException("密码错误")).when(passwords).validate(initiating.getSysUser(), "wrong");
        assertThrows(ServiceException.class, () -> login.unlink("google", initiating, "wrong"));
        verify(accounts, never()).unlink(anyLong(), anyString(), anyString(), anyString());
        var methods = login.methods(initiating);
        for (String key : List.of("googleBound", "googleAvailable", "canUnbindGoogle", "canRemovePassword"))
        {
            assertEquals(true, methods.get(key));
        }
        assertTrue(login.hasAnyActiveProvider(USER));
        when(accounts.unlink(USER, "google", GOOGLE.clientId(), hash)).thenReturn(true);
        assertTrue(login.unlink("google", initiating, "Valid-1234"));
        when(google.available()).thenReturn(false);
        assertEquals(false, login.methods(initiating).get("canRemovePassword"));
        assertFalse(login.hasAnyActiveProvider(USER));
        assertEquals(1, login.availableProviders().size());
        when(accounts.hasProvider(USER, "qq", CLIENT_ID)).thenReturn(true);
        assertTrue(login.hasAnyActiveProvider(USER));
        assertEquals(true, login.methods(initiating).get("canRemovePassword"));
    }
}
