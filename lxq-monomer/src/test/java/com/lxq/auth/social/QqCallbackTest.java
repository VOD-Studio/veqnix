package com.lxq.auth.social;

import com.alibaba.fastjson2.JSONObject;
import com.lxq.common.core.exception.ServiceException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class QqCallbackTest
{
    private static final String SITE = "https://example.org";
    private static final String APPROVED = SITE + "/prod-api/auth/qq/callback";
    private static final String TOKEN = "fixture-token-only";
    private static final String UNION = "UID_" + "a".repeat(32);
    private static final String ME = "https://graph.qq.com/oauth2.0/me";

    private QqLoginProvider configured(boolean webOnly, boolean both)
    {
        var qq = spy(new QqLoginProvider(new QqLoginProperties(true, false, "12345", "test", APPROVED, SITE,
                null, null, "67890", webOnly, both)));
        doAnswer(call -> {
            String uri = call.getArgument(0);
            if (uri.endsWith("/token")) return JSONObject.of("access_token", TOKEN);
            if (uri.endsWith("/get_user_info")) return JSONObject.of("ret", 0);
            return JSONObject.of("client_id", "12345", "openid", "web", "unionid", UNION);
        }).when(qq).get(anyString(), anyMap());
        return qq;
    }

    @Test
    void disabledIgnoresUnexpectedUnionAndWebOnlyDoesNotRequestItOnMobile()
    {
        var disabled = configured(false, false);
        assertNull(disabled.exchange("code").qqUnion());
        verify(disabled).get(ME, Map.of("access_token", TOKEN, "fmt", "json"));
        var staged = configured(true, false);
        assertEquals(UNION, staged.exchange("code").qqUnion().subject());
        verify(staged).get(ME, Map.of("access_token", TOKEN, "fmt", "json", "unionid", "1"));
        doReturn(JSONObject.of("client_id", "67890", "openid", "mobile", "unionid", UNION))
                .when(staged).get(eq(ME), anyMap());
        assertNull(staged.androidIdentity(TOKEN).qqUnion());
        verify(staged).get(ME, Map.of("access_token", TOKEN, "fmt", "json"));
    }

    @Test
    void mobileAndWebRequireCorrectAppAndReceiveSameServerScope()
    {
        var qq = configured(false, true);
        var web = qq.exchange("code");
        assertThrows(ServiceException.class, () -> qq.androidIdentity(TOKEN));
        doReturn(JSONObject.of("client_id", "67890", "openid", "mobile", "unionid", UNION))
                .when(qq).get(eq(ME), anyMap());
        var app = qq.androidIdentity(TOKEN);
        assertNotEquals(web.subject(), app.subject());
        assertEquals("12345:67890", web.qqUnion().scope());
        assertEquals(web.qqUnion(), app.qqUnion());
        assertEquals(UNION, app.qqUnion().subject());
    }

    @Test
    void noPermissionRetriesOnlyBasicIdentityAndRejectsBadUnionValues()
    {
        var qq = configured(false, true);
        doReturn(JSONObject.of("error", 100048), JSONObject.of("client_id", "12345", "openid", "web", "unionid", UNION),
                JSONObject.of("client_id", "12345", "openid", "web", "unionid", "short"),
                JSONObject.of("error", 100016, "client_id", "12345", "openid", "web", "unionid", UNION))
                .when(qq).get(eq(ME), anyMap());
        var fallback = qq.exchange("code");
        assertEquals("web", fallback.subject());
        assertNull(fallback.qqUnion().subject());
        verify(qq).get(ME, Map.of("access_token", TOKEN, "fmt", "json"));
        assertNull(qq.exchange("code").qqUnion().subject());
        assertThrows(ServiceException.class, () -> qq.exchange("code"));
    }

    private QqLoginProvider provider(String callback)
    {
        return new QqLoginProvider(new QqLoginProperties(true, false, "123", "test",
                callback, SITE, null, null, null, false, false));
    }

    @Test
    void sendsApprovedCallbackAndKeepsExistingSiteChecks()
    {
        QqLoginProvider qq = provider(APPROVED);
        assertTrue(qq.available());
        assertFalse(qq.authorizationUrl("state").contains("display=mobile"));
        assertTrue(qq.authorizationUrl("app_" + "a".repeat(64)).contains("display=mobile"));
        assertTrue(qq.authorizationUrl("state").contains("redirect_uri="
                + URLEncoder.encode(APPROVED, StandardCharsets.UTF_8)));
        assertTrue(provider(SITE + "/screen-api/auth/social/qq/callback").available());
        assertFalse(provider("https://other.example.org/prod-api/auth/qq/callback").available());
        assertFalse(provider(APPROVED + "?extra=1").available());
        assertFalse(provider(SITE + "/prod-api/auth/other/callback").available());
    }

    @Test
    void bothRoutesRequireTheBrowserStateBeforeExchangingACode() throws Exception
    {
        SocialLoginService login = mock(SocialLoginService.class);
        QqLoginProvider qq = provider(APPROVED);
        when(login.provider("qq")).thenReturn(qq);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SocialAuthController(login)).build();
        for (String path : new String[] {"/qq/callback", "/social/qq/callback"})
        {
            mvc.perform(get(path).cookie(new Cookie("lxq_social_state", "browser"))
                            .param("state", "invalid").param("code", "code"))
                    .andExpect(status().isFound())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(redirectedUrl(SITE + "/social/callback?error=expired"));
        }
        verify(login, times(2)).consumeState(qq, "browser", "invalid");
        verify(login, never()).accept(any(), any(), any());
    }
}
