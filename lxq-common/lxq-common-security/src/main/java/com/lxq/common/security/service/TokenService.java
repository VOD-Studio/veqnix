package com.lxq.common.security.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.utils.JwtUtils;
import com.lxq.common.core.utils.ServletUtils;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.core.utils.ip.IpUtils;
import com.lxq.common.core.utils.uuid.IdUtils;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.auth.AuthenticatedRequest;
import com.lxq.common.security.auth.LoginDevice;
import com.lxq.common.security.auth.LoginSessionsRevoked;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.model.LoginUser;

/**
 * token验证处理
 * 
 * @author lxq
 */
@Component
public class TokenService
{
    private static final Logger log = LoggerFactory.getLogger(TokenService.class);

    @Autowired
    private RedisService redisService;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    private DeviceGrants grants;

    protected static final long MILLIS_SECOND = 1000;

    protected static final long MILLIS_MINUTE = 60 * MILLIS_SECOND;

    private final static String ACCESS_TOKEN = CacheConstants.LOGIN_TOKEN_KEY;

    /**
     * 创建令牌
     */
    public Map<String, Object> createToken(LoginUser loginUser)
    {
        String token = IdUtils.fastUUID();
        Long userId = loginUser.getSysUser().getUserId();
        String userName = loginUser.getSysUser().getUserName();
        loginUser.setToken(token);
        loginUser.setUserid(userId);
        loginUser.setUsername(userName);
        loginUser.setIpaddr(IpUtils.getIpAddr());
        LoginDevice device = LoginDevice.of(ServletUtils.getRequest());
        loginUser.setAppSession(device.app());
        loginUser.setDeviceSession(device.app() && DeviceGrants.requested(ServletUtils.getRequest()));
        loginUser.setDeviceName(device.name());
        updateSessionExpiry(loginUser);
        loginUser.setSignInTime(loginUser.getLoginTime());
        redisService.setCacheObject(getTokenKey(token), loginUser, lifetimeMinutes(loginUser), TimeUnit.MINUTES);

        if (loginUser.isDeviceSession())
        {
            grants.issue(token, ServletUtils.getResponse());
        }
        return accessToken(loginUser);
    }

    private Map<String, Object> accessToken(LoginUser loginUser)
    {
        // 设备授权只通过 HttpOnly Cookie 续签，页面拿到的访问凭据单独过期。
        Map<String, Object> claimsMap = new HashMap<String, Object>();
        claimsMap.put(SecurityConstants.USER_KEY, loginUser.getToken());
        claimsMap.put(SecurityConstants.DETAILS_USER_ID, loginUser.getUserid());
        claimsMap.put(SecurityConstants.DETAILS_USERNAME, loginUser.getUsername());
        if (loginUser.isDeviceSession())
        {
            claimsMap.put("device", loginUser.getToken());
            claimsMap.put("exp", java.time.Instant.now().getEpochSecond() + DeviceGrants.ACCESS_MINUTES * 60);
        }

        // 接口返回信息
        Map<String, Object> rspMap = new HashMap<String, Object>();
        rspMap.put("access_token", JwtUtils.createToken(claimsMap));
        rspMap.put("expires_in", loginUser.isDeviceSession() ? DeviceGrants.ACCESS_MINUTES : lifetimeMinutes(loginUser));
        return rspMap;
    }

    /**
     * 获取用户身份信息
     *
     * @return 用户信息
     */
    public LoginUser getLoginUser()
    {
        return getLoginUser(ServletUtils.getRequest());
    }

    /**
     * 获取用户身份信息
     *
     * @return 用户信息
     */
    public LoginUser getLoginUser(HttpServletRequest request)
    {
        // 获取请求携带的令牌
        String token = SecurityUtils.getToken(request);
        return getLoginUser(token);
    }

    /**
     * 获取用户身份信息
     *
     * @return 用户信息
     */
    public LoginUser getLoginUser(String token)
    {
        LoginUser user = null;
        try
        {
            if (StringUtils.isNotEmpty(token))
            {
                String userkey = JwtUtils.getUserKey(token);
                user = redisService.getCacheObject(getTokenKey(userkey));
                return user;
            }
        }
        catch (Exception e)
        {
            log.error("获取用户信息异常'{}'", e.getMessage());
        }
        return user;
    }

    /** 仅在子协议令牌与 Servlet 鉴权令牌一致时，复用已经验证过的会话。 */
    public AuthenticatedRequest getWebSocketSession(ServerHttpRequest request, String token)
    {
        if (request instanceof ServletServerHttpRequest servlet)
        {
            AuthenticatedRequest authentication = AuthenticatedRequest.get(servlet.getServletRequest());
            if (authentication != null && token.equals(authentication.token()))
            {
                return authentication;
            }
        }
        Claims claims = JwtUtils.parseToken(token);
        if (claims == null)
        {
            return null;
        }
        LoginUser user = redisService.getCacheObject(getTokenKey(JwtUtils.getUserKey(claims)));
        return user == null ? null : new AuthenticatedRequest(token, claims, user);
    }

    /**
     * 设置用户身份信息
     */
    public void setLoginUser(LoginUser loginUser)
    {
        if (StringUtils.isNotNull(loginUser) && StringUtils.isNotEmpty(loginUser.getToken()))
        {
            refreshToken(loginUser);
        }
    }

    /**
     * 删除用户缓存信息
     */
    public void delLoginUser(String token)
    {
        if (StringUtils.isNotEmpty(token))
        {
            String userkey = JwtUtils.getUserKey(token);
            redisService.deleteObject(getTokenKey(userkey));
        }
    }

    /** 设备授权 180 天，兼容 App 30 天，网页及未声明设备的旧客户端 12 小时。 */
    private static long lifetimeMinutes(LoginUser loginUser)
    {
        if (loginUser.isDeviceSession()) return DeviceGrants.LIFETIME.toMinutes();
        return loginUser.isAppSession() ? CacheConstants.APP_EXPIRATION : CacheConstants.EXPIRATION;
    }

    /**
     * 设备授权单独验证密钥。网页剩余 120 分钟时续期，兼容 App 距上次续期满 1 天时续期
     *
     * @param loginUser
     */
    public void verifyToken(LoginUser loginUser)
    {
        if (loginUser.isDeviceSession()) return;
        long expireTime = loginUser.getExpireTime();
        long currentTime = System.currentTimeMillis();
        long threshold = loginUser.isAppSession()
                ? CacheConstants.APP_EXPIRATION - CacheConstants.APP_REFRESH_INTERVAL : CacheConstants.REFRESH_TIME;
        if (expireTime - currentTime <= threshold * MILLIS_MINUTE)
        {
            refreshToken(loginUser);
        }
    }

    /**
     * 刷新令牌有效期
     *
     * @param loginUser 登录信息
     */
    public void refreshToken(LoginUser loginUser)
    {
        if (loginUser.isDeviceSession())
        {
            // 资料更新不能凭短期访问令牌延长设备授权。
            long remaining = loginUser.getExpireTime() - System.currentTimeMillis();
            if (remaining > 0) redisService.setCacheObjectIfPresent(getTokenKey(loginUser.getToken()), loginUser,
                    remaining, TimeUnit.MILLISECONDS);
            return;
        }
        updateSessionExpiry(loginUser);
        long lifetime = lifetimeMinutes(loginUser);
        // 并发请求可能已读到旧会话，续期时只更新仍存在的会话，避免重新写入已注销的令牌。
        boolean updated = redisService.setCacheObjectIfPresent(getTokenKey(loginUser.getToken()), loginUser,
                lifetime, TimeUnit.MINUTES);
        // 仅通知本次已通过鉴权且确实续期的会话，避免服务端内部更新其他账号时延长当前 Cookie。
        if (updated && ServletUtils.getResponse() != null && ServletUtils.getRequest() != null)
        {
            LoginUser current = AuthenticatedRequest.getLoginUser(ServletUtils.getRequest());
            if (current != null && loginUser.getToken().equals(current.getToken()))
            {
                ServletUtils.getResponse().setHeader("X-LXQ-Session-Minutes", Long.toString(lifetime));
            }
        }
    }

    public Map<String, Object> renewDevice(LoginUser user)
    {
        updateSessionExpiry(user);
        boolean updated = redisService.setCacheObjectIfPresent(getTokenKey(user.getToken()), user,
                DeviceGrants.LIFETIME.toSeconds(), TimeUnit.SECONDS);
        return updated ? accessToken(user) : null;
    }

    private void updateSessionExpiry(LoginUser loginUser)
    {
        loginUser.setLoginTime(System.currentTimeMillis());
        loginUser.setExpireTime(loginUser.getLoginTime() + lifetimeMinutes(loginUser) * MILLIS_MINUTE);
    }

    /**
     * 登录会话是否仍有效（按 JWT 里的 user_key）。WebSocket 长连接只在握手时校验令牌，
     * 之后据此复核：退出登录、重置密码踢下线后，已建立的连接也随之失效。
     */
    public boolean isSessionAlive(String userKey)
    {
        return StringUtils.isNotEmpty(userKey) && Boolean.TRUE.equals(redisService.hasKey(getTokenKey(userKey)));
    }

    /**
     * 删除某用户的全部登录会话（重置密码等凭据变更后强制所有设备重新登录），返回删除的会话数。
     * 会话按 user_key 存放，分批扫描和读取，避免一次扫描阻塞或逐条读取会话。
     */
    public int delLoginUserByUserId(Long userId)
    {
        return delLoginSessions(userId, userKey -> true);
    }

    /** 某用户当前有效的登录会话，供本人查看登录设备。 */
    public List<LoginUser> listLoginSessions(Long userId)
    {
        List<LoginUser> sessions = new ArrayList<>();
        if (userId != null)
        {
            redisService.forEachCacheObject(redisService.keys(ACCESS_TOKEN + "*"), LoginUser.class, (key, user) ->
            {
                if (userId.equals(user.getUserid()) && StringUtils.isNotEmpty(user.getToken()))
                {
                    sessions.add(user);
                }
            });
        }
        return sessions;
    }

    /**
     * 注销某用户的部分登录会话，并关闭它们的实时连接，返回注销的会话数。
     *
     * @param matches 按会话的 user_key 判断是否注销
     */
    public int delLoginSessions(Long userId, Predicate<String> matches)
    {
        if (userId == null)
        {
            return 0;
        }
        Collection<String> keys = redisService.keys(ACCESS_TOKEN + "*");
        Set<String> revokedUserKeys = new HashSet<>();
        redisService.forEachCacheObject(keys, LoginUser.class, (key, user) ->
        {
            String userKey = key.substring(ACCESS_TOKEN.length());
            if (userId.equals(user.getUserid()) && matches.test(userKey) && redisService.deleteObject(key))
            {
                revokedUserKeys.add(userKey);
            }
        });
        if (!revokedUserKeys.isEmpty())
        {
            eventPublisher.publishEvent(new LoginSessionsRevoked(userId, Set.copyOf(revokedUserKeys)));
        }
        return revokedUserKeys.size();
    }

    private String getTokenKey(String token)
    {
        return ACCESS_TOKEN + token;
    }
}
