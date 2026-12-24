package com.lxq.auth.service;

import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.constant.Constants;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.domain.SysUser;

/**
 * 登录密码方法
 * 
 * @author lxq
 */
@Component
public class SysPasswordService
{
    @Autowired
    private RedisService redisService;

    private int maxRetryCount = CacheConstants.PASSWORD_MAX_RETRY_COUNT;

    private Long lockTime = CacheConstants.PASSWORD_LOCK_TIME;

    @Autowired
    private SysRecordLogService recordLogService;

    /**
     * 登录账户密码错误次数缓存键名
     * 
     * @param username 用户名
     * @return 缓存键key
     */
    private String getCacheKey(String username)
    {
        return CacheConstants.PWD_ERR_CNT_KEY + username;
    }

    public void validate(SysUser user, String password)
    {
        String username = user.getUserName();

        Number cached = redisService.getCacheObject(getCacheKey(username));
        long retryCount = cached == null ? 0 : cached.longValue();

        if (retryCount >= maxRetryCount)
        {
            String errMsg = String.format("密码输入错误%s次，帐户锁定%s分钟", maxRetryCount, lockTime);
            recordLogService.recordLogininfor(username, Constants.LOGIN_FAIL,errMsg);
            throw new ServiceException(errMsg);
        }

        if (!matches(user, password))
        {
            // 原子自增：读-加一-写回在并行撞库时会互相覆盖，一批请求全写回 1，锁定永远不触发
            retryCount = redisService.increment(getCacheKey(username), lockTime, TimeUnit.MINUTES);
            recordLogService.recordLogininfor(username, Constants.LOGIN_FAIL, String.format("密码输入错误%s次", retryCount));
            throw new ServiceException("用户不存在/密码错误");
        }
        else
        {
            clearLoginRecordCache(username);
        }
    }

    public boolean matches(SysUser user, String rawPassword)
    {
        return SecurityUtils.matchesPassword(rawPassword, user.getPassword());
    }

    public void clearLoginRecordCache(String loginName)
    {
        if (redisService.hasKey(getCacheKey(loginName)))
        {
            redisService.deleteObject(getCacheKey(loginName));
        }
    }
}
