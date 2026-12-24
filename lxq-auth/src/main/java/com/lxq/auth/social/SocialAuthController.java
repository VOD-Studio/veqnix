package com.lxq.auth.social;

import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.model.LoginUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@RestController
public class SocialAuthController
{
    private static final String BROWSER_COOKIE = "lxq_social_state";
    private static final String APP_COOKIE = "__Host-lxq_app_state";
    private static final String SESSION_COOKIE = "lxq_social_session";
    private final SocialLoginService login;

    public SocialAuthController(SocialLoginService login)
    {
        this.login = login;
    }

    @ModelAttribute
    public void preventCaching(HttpServletResponse response)
    {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }

    @GetMapping("/social/providers")
    public R<List<Map<String, Object>>> providers()
    {
        return R.ok(login.availableProviders());
    }

    @GetMapping("/social/methods")
    public R<Map<String, Object>> methods()
    {
        return R.ok(login.methods(initiatingUser()));
    }

    @GetMapping("/social/{provider}/start")
    public void start(@PathVariable String provider, @RequestParam(required = false) String redirect,
            HttpServletResponse response)
    {
        SocialProvider configuration = login.provider(provider);
        SocialLoginService.Start start = login.start(configuration, redirect);
        cookie(response, configuration, SESSION_COOKIE, "", Duration.ZERO);
        rememberAuthorization(response, configuration, start, SocialLoginService.STATE_TTL);
        redirect(response, start.url());
    }

    @PostMapping(value = "/social/app/{mode:login|bind}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public R<Map<String, String>> appLogin(@PathVariable String mode, @RequestBody Map<String, String> body,
                                           HttpServletRequest request)
    {
        SocialProvider provider = appProvider(body, request);
        LoginUser user = "bind".equals(mode) ? initiatingUser() : null;
        String transaction = login.createAppAuthorization(provider, body, user);
        return R.ok(provider instanceof QqAndroidProvider
                ? Map.of("transaction", transaction, "appId", provider.clientId()) : Map.of("transaction", transaction));
    }

    @PostMapping(value = "/social/app/qq-native", consumes = MediaType.APPLICATION_JSON_VALUE)
    public R<Map<String, String>> nativeQq(@RequestBody Map<String, String> body, HttpServletRequest request)
    {
        if (!(appProvider(body, request) instanceof QqAndroidProvider qq))
            throw new ServiceException("手机 QQ 授权来源无效");
        return R.ok(Map.of("code", login.nativeQqReceipt(qq, body)));
    }

    @GetMapping("/social/app/start")
    public void appStart(@RequestParam(required = false) String transaction, HttpServletResponse response)
    {
        try
        {
            var flow = login.consumeAppStart(transaction);
            SocialProvider provider = login.provider(flow.app().provider());
            var start = login.start(provider, flow);
            cookie(response, provider, APP_COOKIE, start.browser(), SocialLoginService.STATE_TTL);
            redirect(response, start.url());
        }
        catch (ServiceException ex)
        {
            redirect(response, "/app/oauth/callback");
        }
    }

    @PostMapping(value = "/social/app/{mode:login|bind}/exchange", consumes = MediaType.APPLICATION_JSON_VALUE)
    public R<Map<String, Object>> appExchange(@PathVariable String mode, @RequestBody Map<String, String> body,
                                              HttpServletRequest request)
    {
        SocialProvider provider = appProvider(body, request);
        return R.ok(login.appExchange(provider, "bind".equals(mode) ? initiatingUser() : null, body));
    }

    private SocialProvider appProvider(Map<String, String> body, HttpServletRequest request)
    {
        SocialProvider provider = login.provider(body.get("provider"));
        if (!List.of("google", "qq", QqAndroidProvider.ID).contains(provider.id()) || !provider.portalOrigin().startsWith("https://")
                || !provider.portalOrigin().equals(request.getHeader(HttpHeaders.ORIGIN)))
        {
            throw new ServiceException("请从云门户客户端发起授权");
        }
        return provider;
    }

    @PostMapping(value = "/social/{provider}/bind-start", consumes = MediaType.APPLICATION_JSON_VALUE)
    public R<Map<String, String>> startBinding(@PathVariable String provider, @RequestBody PasswordBody body,
            HttpServletRequest request, HttpServletResponse response)
    {
        SocialProvider configuration = login.provider(provider);
        checkOrigin(request, configuration);
        return R.ok(rememberAuthorization(response, configuration,
                login.startBind(configuration, initiatingUser(), body.password()), SocialLoginService.BIND_HINT_TTL));
    }

    @PostMapping(value = "/social/{provider}/unlink", consumes = MediaType.APPLICATION_JSON_VALUE)
    public R<Boolean> unlink(@PathVariable String provider, @RequestBody PasswordBody body, HttpServletRequest request)
    {
        SocialProvider configuration = login.provider(provider);
        checkOrigin(request, configuration);
        return R.ok(login.unlink(configuration.id(), initiatingUser(), body.password()));
    }

    // QQ 互联已审核的回调路径不含 /social，复用同一套浏览器状态校验和授权码交换。
    @GetMapping("/qq/callback")
    public void qqCallback(@RequestParam(required = false) String code,
            @RequestParam(required = false) String state, @CookieValue(name = BROWSER_COOKIE, required = false) String browser,
            @CookieValue(name = APP_COOKIE, required = false) String appBrowser,
            HttpServletResponse response)
    {
        callback("qq", code, state, browser, appBrowser, response);
    }

    @GetMapping("/social/{provider}/callback")
    public void callback(@PathVariable String provider, @RequestParam(required = false) String code,
            @RequestParam(required = false) String state, @CookieValue(name = BROWSER_COOKIE, required = false) String browser,
            @CookieValue(name = APP_COOKIE, required = false) String appBrowser,
            HttpServletResponse response)
    {
        SocialProvider configuration = login.provider(provider);
        String portal = configuration.portalOrigin();
        boolean app = SocialLoginService.appState(state);
        if (app) browser = appBrowser;
        SocialLoginService.Authorization flow = login.consumeState(configuration, browser, state);
        if (flow == null)
        {
            if (app)
            {
                redirect(response, portal + "/app/oauth/callback");
                return;
            }
            String destination = "/social/callback?error=expired";
            if (login.consumeBindingHint(configuration, browser, state))
            {
                cookie(response, configuration, BROWSER_COOKIE, "", Duration.ZERO);
                destination = SocialLoginService.bindingDestination(configuration) + "&" + configuration.id() + "=expired";
            }
            redirect(response, portal + destination);
            return;
        }
        cookie(response, configuration, app ? APP_COOKIE : BROWSER_COOKIE, "", Duration.ZERO);
        if (code == null || code.isBlank())
        {
            redirect(response, portal + callbackError(configuration.id(), flow, "cancelled"));
            return;
        }
        try
        {
            if (code.length() > 2048)
            {
                throw new ServiceException("授权码无效");
            }
            SocialLoginService.Callback result = login.accept(configuration, code, flow);
            if (result.ticket() != null)
            {
                cookie(response, configuration, SESSION_COOKIE, result.ticket(), SocialLoginService.LOGIN_TTL);
            }
            redirect(response, portal + result.destination());
        }
        catch (ServiceException ex)
        {
            String error = Integer.valueOf(409).equals(ex.getCode()) ? "conflict" : "failed";
            redirect(response, portal + callbackError(configuration.id(), flow, error));
        }
    }

    @GetMapping("/social/session")
    public R<Map<String, Object>> session(@CookieValue(name = SESSION_COOKIE, required = false) String ticket)
    {
        return R.ok(login.session(ticket));
    }

    @PostMapping(value = "/social/exchange", consumes = MediaType.APPLICATION_JSON_VALUE)
    public R<Map<String, Object>> exchange(@CookieValue(name = SESSION_COOKIE, required = false) String ticket,
            HttpServletRequest request, HttpServletResponse response)
    {
        SocialProvider provider = login.provider((String) login.session(ticket).get("provider"));
        checkOrigin(request, provider);
        Map<String, Object> result = login.exchange(ticket);
        cookie(response, provider, SESSION_COOKIE, "", Duration.ZERO);
        return R.ok(result);
    }

    private static LoginUser initiatingUser()
    {
        LoginUser user = SecurityUtils.getLoginUser();
        if (user == null || user.getUserid() == null || user.getToken() == null)
        {
            throw new ServiceException("登录状态已失效，请重新登录", 401);
        }
        return user;
    }

    private String callbackError(String providerId, SocialLoginService.Authorization flow, String error)
    {
        if (flow.app() != null) return login.appCallback(flow, null, error).destination();
        return flow.intent() == SocialLoginService.Intent.LOGIN
                ? "/social/callback?error=" + error : flow.destination() + "&" + providerId + "=" + error;
    }

    private static void checkOrigin(HttpServletRequest request, SocialProvider provider)
    {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (!provider.portalOrigin().equals(origin) && (origin != null
                || "cross-site".equals(request.getHeader("Sec-Fetch-Site"))))
        {
            throw new ServiceException("请从门户页面发起登录");
        }
    }

    private static Map<String, String> rememberAuthorization(HttpServletResponse response, SocialProvider provider,
            SocialLoginService.Start start, Duration cookieTtl)
    {
        cookie(response, provider, BROWSER_COOKIE, start.browser(), cookieTtl);
        return Map.of("url", start.url());
    }

    private static void cookie(HttpServletResponse response, SocialProvider provider, String name, String value, Duration ttl)
    {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(name, value).httpOnly(true)
                .secure("https".equals(URI.create(provider.redirectUri()).getScheme())).sameSite("Lax")
                .path("/").maxAge(ttl).build().toString());
    }

    private static void redirect(HttpServletResponse response, String target)
    {
        response.setStatus(HttpServletResponse.SC_FOUND);
        response.setHeader(HttpHeaders.LOCATION, target);
    }

    public record PasswordBody(String password) {}
}
