package com.lxq.auth.social;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONException;
import com.lxq.auth.service.SysLoginService;
import com.lxq.auth.service.SysPasswordService;
import com.lxq.auth.service.SysRecordLogService;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.constant.Constants;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.utils.ip.IpUtils;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.service.TokenService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.RemoteUserService;
import com.lxq.system.api.SocialAccountService;
import com.lxq.system.api.domain.SocialIdentity;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.api.model.LoginUser;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
public class SocialLoginService
{
    static final Duration STATE_TTL = Duration.ofMinutes(5);
    // 绑定超时后仅保留回跳提示，标记不能用于兑换授权或识别用户。
    static final Duration BIND_HINT_TTL = STATE_TTL.plusMinutes(5);
    static final Duration LOGIN_TTL = Duration.ofMinutes(2);
    private static final String SESSION_KEY = "social:session:";
    private final SecureRandom random = new SecureRandom();
    private final List<SocialProvider> providers;
    private final RedisService redis;
    private final SocialAccountService accounts;
    private final RemoteUserService users;
    private final SysLoginService loginService;
    private final SysPasswordService passwords;
    private final SysRecordLogService logService;
    private final TokenService tokens;

    public SocialLoginService(List<SocialProvider> providers, RedisService redis, SocialAccountService accounts,
            RemoteUserService users, SysLoginService loginService, SysPasswordService passwords,
            SysRecordLogService logService, TokenService tokens)
    {
        this.providers = providers;
        this.redis = redis;
        this.accounts = accounts;
        this.users = users;
        this.loginService = loginService;
        this.passwords = passwords;
        this.logService = logService;
        this.tokens = tokens;
    }

    public List<Map<String, Object>> availableProviders()
    {
        return providers.stream().filter(SocialProvider::available)
                .map(provider -> Map.<String, Object>of("id", provider.id(), "name", provider.displayName(),
                        "available", true, "demo", provider.demo())).toList();
    }

    public SocialProvider provider(String id)
    {
        return configuredProvider(id).filter(SocialProvider::available)
                .orElseThrow(() -> new ServiceException("该登录方式暂未开放"));
    }

    public boolean hasAnyActiveProvider(Long userId)
    {
        return providers.stream().anyMatch(provider -> !(provider instanceof QqAndroidProvider) && provider.available()
                && accounts.hasProvider(userId, provider.id(), provider.clientId()));
    }

    private String qqScope(String provider)
    {
        return configuredProvider("qq").filter(QqLoginProvider.class::isInstance)
                .map(QqLoginProvider.class::cast).map(qq -> qq.unionScope(provider)).orElse(null);
    }

    public Map<String, Object> methods(LoginUser initiating)
    {
        SysUser user = account(initiating.getUserid()).getSysUser();
        String email = user.getEmail() == null ? "" : user.getEmail();
        boolean hasPassword = SecurityUtils.hasUsablePassword(user.getPassword());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("hasPassword", hasPassword);
        result.put("email", email);
        result.put("emailVerified", !email.isBlank() && "1".equals(user.getEmailVerified()));
        boolean hasActive = false;
        boolean webQq = false;
        boolean mobileQq = false;
        for (SocialProvider provider : providers)
        {
            String id = provider.id();
            boolean available = provider.available();
            boolean bound = accounts.hasProvider(user.getUserId(), id, provider.clientId());
            result.put(id + "Available", available);
            if ("qq".equals(id)) webQq = bound;
            else if (QqAndroidProvider.ID.equals(id)) mobileQq = bound;
            else
            {
                result.put(id + "Bound", bound);
                result.put("canUnbind" + Character.toUpperCase(id.charAt(0)) + id.substring(1), bound && hasPassword);
            }
            hasActive |= available && bound && !(provider instanceof QqAndroidProvider);
        }
        String scope = qqScope(QqAndroidProvider.ID);
        boolean linked = scope != null && accounts.hasProvider(user.getUserId(), "qqunion", scope);
        result.put("qqBound", webQq || mobileQq);
        result.put("canUnbindQq", (webQq || mobileQq) && hasPassword);
        result.put("qqUnionEnabled", scope != null);
        result.put("qqLinked", linked);
        if (!linked && (webQq || mobileQq))
        {
            result.put("qqLegacyChannel", webQq && mobileQq ? "both" : mobileQq ? "android" : "web");
        }
        result.put("canRemovePassword", hasPassword && hasActive);
        return result;
    }

    Start start(SocialProvider provider, String redirect)
    {
        if (provider instanceof QqAndroidProvider) throw expired();
        checkAccess("start", 30);
        return start(provider, new Authorization(Intent.LOGIN, localPath(redirect), null, null, null, null));
    }

    Start startBind(SocialProvider provider, LoginUser initiating, String password)
    {
        if (provider instanceof QqAndroidProvider) throw expired();
        return start(provider, binding(provider, initiating, password, null));
    }

    private Authorization binding(SocialProvider provider, LoginUser initiating, String password, AppFlow app)
    {
        checkAccess("bind-start", 15);
        SysUser user = account(initiating.getUserid()).getSysUser();
        if (provider instanceof QqAndroidProvider && qqScope(QqAndroidProvider.ID) == null)
        {
            throw new ServiceException("请先使用 QQ 网页授权");
        }
        if (providers.stream().anyMatch(p -> (p.id().equals(provider.id())
                || SocialIdentity.isQq(provider.id()) && SocialIdentity.isQq(p.id()))
                && accounts.hasProvider(user.getUserId(), p.id(), p.clientId())))
        {
            throw new ServiceException("当前账号已绑定此登录方式");
        }
        if (SecurityUtils.hasUsablePassword(user.getPassword()))
        {
            checkPassword(user, password);
        }
        return new Authorization(Intent.BIND, bindingDestination(provider),
                user.getUserId(), initiating.getToken(), user.getPassword(), app);
    }

    static String bindingDestination(SocialProvider provider)
    {
        return "/me?tab=security&method=" + provider.id();
    }

    public boolean unlinkQq(LoginUser initiating, String password)
    {
        return unlink("qq", initiating, password);
    }

    public boolean unlink(String providerId, LoginUser initiating, String password)
    {
        checkAccess("unlink", 15);
        SocialProvider provider = provider(providerId);
        if (provider.clientId() == null || provider.clientId().isBlank())
        {
            throw new ServiceException(provider.displayName() + " 登录暂未配置");
        }
        SysUser user = account(initiating.getUserid()).getSysUser();
        if (!SecurityUtils.hasUsablePassword(user.getPassword()))
        {
            throw new ServiceException("请先添加密码登录，再解除 " + provider.displayName() + " 绑定");
        }
        checkPassword(user, password);
        return accounts.unlink(user.getUserId(), provider.id(), provider.clientId(), user.getPassword());
    }

    Authorization consumeState(SocialProvider provider, String browser, String state)
    {
        if (!validToken(browser) || (!validToken(state) && !appState(state)))
        {
            return null;
        }
        String raw = redis.getAndDeleteCacheObject(stateKey(provider, browser, state));
        if (raw == null || !raw.startsWith("{"))
        {
            return null;
        }
        try
        {
            Authorization flow = JSON.parseObject(raw, Authorization.class);
            if (flow != null && flow.app() == null && flow.intent() == Intent.BIND)
            {
                consumeBindingHint(provider, browser, state);
            }
            return flow != null && flow.intent() != null ? flow : null;
        }
        catch (JSONException ex)
        {
            // 部署前发出的旧授权状态类型已移除，按过期处理。
            return null;
        }
    }

    boolean consumeBindingHint(SocialProvider provider, String browser, String state)
    {
        return validToken(browser) && validToken(state)
                && "bind".equals(redis.getAndDeleteCacheObject("hint:" + stateKey(provider, browser, state)));
    }

    Callback accept(SocialProvider provider, String code, Authorization flow)
    {
        SocialIdentity identity = verifyIdentity(provider, code, flow);
        if (flow.app() != null)
        {
            return appCallback(flow, identity, null);
        }
        if (flow.intent() == Intent.BIND)
        {
            boolean bound = bind(flow, identity);
            return new Callback(null, flow.destination() + "&" + provider.id() + "=" + (bound ? "bound" : "conflict"));
        }
        return signIn(identity, flow.destination(), resolveLogin(identity));
    }

    private boolean bind(Authorization flow, SocialIdentity identity)
    {
        try
        {
            return accounts.bind(flow.userId(), identity, flow.expectedPasswordHash());
        }
        catch (ServiceException ex)
        {
            if (Integer.valueOf(409).equals(ex.getCode())) return false;
            throw ex;
        }
    }

    private SocialIdentity verifyIdentity(SocialProvider provider, String code, Authorization flow)
    {
        checkAccess("callback", 30);
        requireInitiatingSession(flow);
        SocialIdentity identity = provider.exchange(code);
        if (!provider.id().equals(identity.provider()) || !provider.clientId().equals(identity.clientId()))
        {
            throw new ServiceException("登录授权来源无效");
        }
        requireInitiatingSession(flow);
        return identity;
    }

    // App 只拿到随机事务号。系统浏览器负责种临时 Cookie，首次回调不创建账号或发放会话。
    String createAppAuthorization(SocialProvider provider, Map<String, String> body, LoginUser initiating)
    {
        checkAccess("app-create", 30);
        String challenge = body.get("challenge");
        if (!validProof(challenge)) throw expired();
        String transaction = token(32);
        var app = new AppFlow(transaction, provider.id(), challenge);
        var flow = initiating == null
                ? new Authorization(Intent.LOGIN, localPath(body.get("redirect")), null, null, null, app)
                : binding(provider, initiating, body.get("password"), app);
        boolean nativeQq = provider instanceof QqAndroidProvider;
        redis.setCacheObject((nativeQq ? "social:app:qq:" : "social:app:start:") + transaction,
                JSON.toJSONString(flow), nativeQq ? STATE_TTL.toSeconds() : 60L, TimeUnit.SECONDS);
        return transaction;
    }

    String nativeQqReceipt(QqAndroidProvider provider, Map<String, String> body)
    {
        checkAccess("app-qq", 30);
        String transaction = body.get("transaction");
        String verifier = body.get("verifier");
        if (!validToken(transaction) || !validProof(verifier)) throw expired();
        String key = "social:app:qq:" + transaction;
        String raw = redis.getCacheObject(key);
        if (raw == null) throw expired();
        Authorization flow = JSON.parseObject(raw, Authorization.class);
        if (!provider.id().equals(flow.app().provider()) || !transaction.equals(flow.app().transaction())
                || !MessageDigest.isEqual(challenge(verifier), flow.app().challenge().getBytes(StandardCharsets.US_ASCII))
                || !raw.equals(redis.getAndDeleteCacheObject(key))) throw expired();
        requireInitiatingSession(flow);
        SocialIdentity identity = provider.verify(body.get("accessToken"));
        return storeAppResult(new AppResult(flow, identity, null));
    }

    Authorization consumeAppStart(String transaction)
    {
        checkAccess("app-start", 30);
        String raw = validToken(transaction) ? redis.getAndDeleteCacheObject("social:app:start:" + transaction) : null;
        if (raw == null) throw expired();
        return JSON.parseObject(raw, Authorization.class);
    }

    Callback appCallback(Authorization flow, SocialIdentity identity, String error)
    {
        String code = storeAppResult(new AppResult(flow, identity, error));
        return new Callback(null, "/app/oauth/callback#code=" + code + "&transaction=" + flow.app().transaction());
    }

    private String storeAppResult(AppResult result)
    {
        String code = token(32);
        redis.setCacheObject("social:app:result:" + code, JSON.toJSONString(result), 90L, TimeUnit.SECONDS);
        return code;
    }

    Map<String, Object> appExchange(SocialProvider provider, LoginUser initiating, Map<String, String> body)
    {
        checkAccess("app-exchange", 30);
        String code = body.get("code");
        String verifier = body.get("verifier");
        if (!validToken(code) || !validProof(verifier)) throw expired();
        String key = "social:app:result:" + code;
        String raw = redis.getCacheObject(key);
        if (raw == null) throw expired();
        AppResult result = JSON.parseObject(raw, AppResult.class);
        Authorization flow = result.flow();
        AppFlow app = flow.app();
        if (!app.provider().equals(provider.id()) || !app.transaction().equals(body.get("transaction"))
                || flow.intent() != (initiating == null ? Intent.LOGIN : Intent.BIND)
                || (initiating != null && (!flow.userId().equals(initiating.getUserid())
                || !flow.userKey().equals(initiating.getToken())))
                || !MessageDigest.isEqual(app.challenge().getBytes(StandardCharsets.US_ASCII), challenge(verifier)))
        {
            throw expired();
        }
        requireInitiatingSession(flow);
        // 校验失败不消耗合法发起者的凭证。并发兑换只有原子删除成功的请求能继续。
        if (!raw.equals(redis.getAndDeleteCacheObject(key))) throw expired();
        if (result.error() != null) return Map.of("error", result.error());
        if (!provider.id().equals(result.identity().provider()) || !provider.clientId().equals(result.identity().clientId())) throw expired();
        SocialIdentity identity = result.identity();
        if (SocialIdentity.isQq(identity.provider()) && !java.util.Objects.equals(qqScope(identity.provider()),
                identity.qqUnion() == null ? null : identity.qqUnion().scope())) throw expired();
        if (flow.intent() == Intent.BIND)
        {
            boolean bound = bind(flow, identity);
            return Map.of("status", bound ? "bound" : "conflict");
        }
        Long userId;
        try
        {
            userId = resolveLogin(identity);
        }
        catch (ServiceException ex)
        {
            if (Integer.valueOf(409).equals(ex.getCode())) return Map.of("error", "conflict");
            throw ex;
        }
        if (provider instanceof QqAndroidProvider && userId == null) return Map.of("error", "unbound");
        return exchange(signIn(identity, flow.destination(), userId).ticket());
    }

    private static boolean validProof(String value)
    {
        return value != null && value.matches("[A-Za-z0-9_-]{43}");
    }

    private static byte[] challenge(String verifier)
    {
        try
        {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encode(hash);
        }
        catch (NoSuchAlgorithmException ex)
        {
            throw new IllegalStateException(ex);
        }
    }

    public Map<String, Object> session(String ticket)
    {
        Session session = read(ticket);
        SocialProvider provider = provider(session.identity().provider());
        return Map.of("status", "complete", "provider", provider.id(), "providerName", provider.displayName(),
                "demo", provider.demo(), "redirect", session.redirect());
    }

    public Map<String, Object> exchange(String ticket)
    {
        checkAccess("exchange", 30);
        Session session = read(ticket);
        String consumed = redis.getAndDeleteCacheObject(SESSION_KEY + ticket);
        if (consumed == null || !session.userId().equals(accounts.findUserId(session.identity())))
        {
            throw expired();
        }
        LoginUser login = account(session.userId());
        SysUser user = login.getSysUser();
        String name = provider(session.identity().provider()).displayName();
        loginService.recordLoginInfo(user.getUserId());
        logService.recordLogininfor(user.getUserName(), Constants.LOGIN_SUCCESS, name + "登录成功");
        Map<String, Object> response = new HashMap<>(tokens.createToken(login));
        response.put("firstLogin", session.firstLogin());
        response.put("userId", String.valueOf(user.getUserId()));
        response.put("redirect", session.redirect());
        return response;
    }

    Start start(SocialProvider provider, Authorization flow)
    {
        String browser = token(32);
        String state = (flow.app() == null ? "" : "app_") + token(32);
        redis.setCacheObject(stateKey(provider, browser, state), JSON.toJSONString(flow),
                STATE_TTL.toSeconds(), TimeUnit.SECONDS);
        if (flow.app() == null && flow.intent() == Intent.BIND)
        {
            redis.setCacheObject("hint:" + stateKey(provider, browser, state), "bind",
                    BIND_HINT_TTL.toSeconds(), TimeUnit.SECONDS);
        }
        return new Start(browser, provider.authorizationUrl(state));
    }

    private void requireInitiatingSession(Authorization flow)
    {
        if (flow.intent() != Intent.LOGIN && !tokens.isSessionAlive(flow.userKey()))
        {
            throw new ServiceException("登录状态已失效，请重新登录");
        }
    }

    private Long resolveLogin(SocialIdentity identity)
    {
        return identity.qqUnion() == null ? accounts.findUserId(identity)
                : accounts.resolveQqLogin(identity, qqScope(QqAndroidProvider.ID) != null);
    }

    private Callback signIn(SocialIdentity identity, String destination, Long userId)
    {
        boolean firstLogin = false;
        if (userId == null)
        {
            if (QqAndroidProvider.ID.equals(identity.provider())) throw expired();
            SysUser user = new SysUser();
            String username = "s_" + token(9);
            user.setUserName(username);
            user.setNickName(identity.nickname().isBlank() ? username : identity.nickname());
            user.setAvatar(identity.avatar());
            user.setSex(identity.sex());
            try
            {
                userId = accounts.register(identity, user);
                firstLogin = true;
            }
            catch (ServiceException ex)
            {
                // 同一身份可能刚由另一个授权请求创建，注册事务回滚后重新读取绑定。
                userId = resolveLogin(identity);
                if (userId == null)
                {
                    throw ex;
                }
            }
        }
        String ticket = token(32);
        Session session = new Session(identity, userId, destination, firstLogin);
        redis.setCacheObject(SESSION_KEY + ticket, JSON.toJSONString(session), LOGIN_TTL.toSeconds(), TimeUnit.SECONDS);
        return new Callback(ticket, "/social/callback?complete=1");
    }

    private LoginUser account(Long userId)
    {
        R<LoginUser> result = users.getUserInfoById(userId, SecurityConstants.INNER);
        LoginUser login = result == null || R.isError(result) ? null : result.getData();
        SysUser user = login == null ? null : login.getSysUser();
        if (user == null || !"0".equals(user.getStatus()) || !"0".equals(user.getDelFlag()))
        {
            throw new ServiceException("账号已停用或不存在，请联系管理员");
        }
        return login;
    }

    private void checkPassword(SysUser user, String password)
    {
        if (password == null || password.isBlank())
        {
            throw new ServiceException("请输入当前登录密码");
        }
        passwords.validate(user, password);
    }

    private Session read(String ticket)
    {
        String raw = validToken(ticket) ? redis.getCacheObject(SESSION_KEY + ticket) : null;
        if (raw == null)
        {
            throw expired();
        }
        Session session = JSON.parseObject(raw, Session.class);
        provider(session.identity().provider());
        if (session.userId() == null)
        {
            throw expired();
        }
        return session;
    }

    private java.util.Optional<SocialProvider> configuredProvider(String id)
    {
        if (id == null || !id.matches("[a-z0-9-]{1,32}"))
        {
            return java.util.Optional.empty();
        }
        return providers.stream().filter(provider -> provider.id().equals(id)).findFirst();
    }

    private void checkAccess(String action, long limit)
    {
        String ip = IpUtils.getIpAddr();
        Object blacklisted = redis.getCacheObject(CacheConstants.SYS_LOGIN_BLACKIPLIST);
        if (blacklisted instanceof String patterns && IpUtils.isMatchedIp(patterns, ip))
        {
            throw new ServiceException("访问 IP 已被列入系统黑名单");
        }
        if (redis.increment("social:rate:" + action + ":" + ip, 1, TimeUnit.MINUTES) > limit)
        {
            throw new ServiceException("操作过于频繁，请稍后再试");
        }
    }

    private String token(int bytes)
    {
        byte[] value = new byte[bytes];
        random.nextBytes(value);
        return HexFormat.of().formatHex(value);
    }

    private static boolean validToken(String value)
    {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    static boolean appState(String state)
    {
        return state != null && state.startsWith("app_") && validToken(state.substring(4));
    }

    private static String stateKey(SocialProvider provider, String browser, String state)
    {
        return "social:state:" + provider.id() + ":" + browser + ":" + state;
    }

    static String localPath(String value)
    {
        if (value == null || value.length() > 1024 || !value.startsWith("/"))
        {
            return "/";
        }
        try
        {
            URI uri = URI.create(value);
            String path = uri.getPath();
            if (!value.startsWith("//") && uri.getRawAuthority() == null && path.startsWith("/")
                    && !path.startsWith("//") && path.indexOf('\\') < 0 && path.chars().noneMatch(Character::isISOControl)
                    && !uri.normalize().getPath().startsWith("/social/callback"))
            {
                return value;
            }
        }
        catch (IllegalArgumentException ex)
        {
            // 非法回跳地址使用门户首页。
        }
        return "/";
    }

    private static ServiceException expired()
    {
        return new ServiceException("登录授权已失效，请重新发起登录");
    }

    enum Intent { LOGIN, BIND }

    record AppFlow(String transaction, String provider, String challenge) {}
    record AppResult(Authorization flow, SocialIdentity identity, String error) {}
    record Authorization(Intent intent, String destination, Long userId, String userKey, String expectedPasswordHash,
                         AppFlow app) {}
    record Start(String browser, String url) {}
    record Callback(String ticket, String destination) {}
    record Session(SocialIdentity identity, Long userId, String redirect, boolean firstLogin) {}
}
