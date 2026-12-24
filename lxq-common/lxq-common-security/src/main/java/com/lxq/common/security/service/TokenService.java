package com.lxq.common.security.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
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

    protected static final long MILLIS_SECOND = 1000;

    protected static final long MILLIS_MINUTE = 60 * MILLIS_SECOND;

    private final static long TOKEN_EXPIRE_TIME = CacheConstants.EXPIRATION;

    private final static String ACCESS_TOKEN = CacheConstants.LOGIN_TOKEN_KEY;

    private final static Long TOKEN_REFRESH_THRESHOLD_MINUTES = CacheConstants.REFRESH_TIME * MILLIS_MINUTE;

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
        updateSessionExpiry(loginUser);
        redisService.setCacheObject(getTokenKey(token), loginUser, TOKEN_EXPIRE_TIME, TimeUnit.MINUTES);

        // Jwt存储信息
        Map<String, Object> claimsMap = new HashMap<String, Object>();
        claimsMap.put(SecurityConstants.USER_KEY, token);
        claimsMap.put(SecurityConstants.DETAILS_USER_ID, userId);
        claimsMap.put(SecurityConstants.DETAILS_USERNAME, userName);

        // 接口返回信息
        Map<String, Object> rspMap = new HashMap<String, Object>();
        rspMap.put("access_token", JwtUtils.createToken(claimsMap));
        rspMap.put("expires_in", TOKEN_EXPIRE_TIME);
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

    /**
     * 验证令牌有效期，相差不足120分钟，自动刷新缓存
     *
     * @param loginUser
     */
    public void verifyToken(LoginUser loginUser)
    {
        long expireTime = loginUser.getExpireTime();
        long currentTime = System.currentTimeMillis();
        if (expireTime - currentTime <= TOKEN_REFRESH_THRESHOLD_MINUTES)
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
        updateSessionExpiry(loginUser);
        // 并发请求可能已读到旧会话，续期时只更新仍存在的会话，避免重新写入已注销的令牌。
        boolean updated = redisService.setCacheObjectIfPresent(getTokenKey(loginUser.getToken()), loginUser,
                TOKEN_EXPIRE_TIME, TimeUnit.MINUTES);
        // 仅通知本次已通过鉴权且确实续期的会话，避免服务端内部更新其他账号时延长当前 Cookie。
        if (updated && ServletUtils.getResponse() != null && ServletUtils.getRequest() != null)
        {
            LoginUser current = AuthenticatedRequest.getLoginUser(ServletUtils.getRequest());
            if (current != null && loginUser.getToken().equals(current.getToken()))
            {
                ServletUtils.getResponse().setHeader("X-LXQ-Session-Minutes", Long.toString(TOKEN_EXPIRE_TIME));
            }
        }
    }

    private void updateSessionExpiry(LoginUser loginUser)
    {
        loginUser.setLoginTime(System.currentTimeMillis());
        loginUser.setExpireTime(loginUser.getLoginTime() + TOKEN_EXPIRE_TIME * MILLIS_MINUTE);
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
        if (userId == null)
        {
            return 0;
        }
        Collection<String> keys = redisService.keys(ACCESS_TOKEN + "*");
        Set<String> revokedUserKeys = new HashSet<>();
        redisService.forEachCacheObject(keys, LoginUser.class, (key, user) ->
        {
            if (userId.equals(user.getUserid()) && redisService.deleteObject(key))
            {
                revokedUserKeys.add(key.substring(ACCESS_TOKEN.length()));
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
