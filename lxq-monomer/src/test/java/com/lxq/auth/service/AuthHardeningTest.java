package com.lxq.auth.service;

import com.lxq.auth.remote.RemoteVerificationMailService;
import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.constant.EmailVerificationConstants;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.domain.SysUser;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 认证中心加固回归：邮箱验证码限次、密码错误计数原子化、微信回跳地址校验。
 */
class AuthHardeningTest
{
    private static final String EMAIL = "victim@example.com";

    @Test
    void emailCodeIsInvalidatedAfterRepeatedWrongGuesses()
    {
        RedisService redis = mock(RedisService.class);
        String key = EmailVerificationConstants.codeKey(EmailVerificationConstants.SCENE_RESET_PASSWORD, EMAIL);
        when(redis.<String>getCacheObject(key)).thenReturn("654321");
        when(redis.increment(eq(key + ":fail"), anyLong(), any(TimeUnit.class))).thenReturn(1L, 2L, 3L, 4L, 5L);
        EmailVerificationService service = new EmailVerificationService(redis, mock(RemoteVerificationMailService.class));

        for (int i = 1; i < EmailVerificationService.MAX_VERIFY_FAILURES; i++)
        {
            ServiceException e = assertThrows(ServiceException.class,
                    () -> service.verifyAndConsume(EMAIL, EmailVerificationConstants.SCENE_RESET_PASSWORD, "000000"));
            assertEquals("邮箱验证码不正确", e.getMessage());
        }
        verify(redis, never()).deleteObject(key);

        ServiceException last = assertThrows(ServiceException.class,
                () -> service.verifyAndConsume(EMAIL, EmailVerificationConstants.SCENE_RESET_PASSWORD, "000000"));
        assertTrue(last.getMessage().contains("次数过多"), last.getMessage());
        verify(redis).deleteObject(key);
    }

    @Test
    void correctEmailCodeConsumesAndClearsFailureCounter()
    {
        RedisService redis = mock(RedisService.class);
        String key = EmailVerificationConstants.codeKey(EmailVerificationConstants.SCENE_REGISTER, EMAIL);
        when(redis.<String>getCacheObject(key)).thenReturn("123456");
        when(redis.<String>getAndDeleteCacheObject(key)).thenReturn("123456");
        EmailVerificationService service = new EmailVerificationService(redis, mock(RemoteVerificationMailService.class));

        service.verifyAndConsume(EMAIL, EmailVerificationConstants.SCENE_REGISTER, "123456");

        verify(redis).deleteObject(key + ":fail");
        verify(redis, never()).increment(anyString(), anyLong(), any(TimeUnit.class));
    }

    @Test
    void wrongPasswordIncrementsCounterAtomically()
    {
        RedisService redis = mock(RedisService.class);
        when(redis.increment(eq(CacheConstants.PWD_ERR_CNT_KEY + "alice"), anyLong(), any(TimeUnit.class))).thenReturn(1L);
        SysPasswordService service = passwordService(redis);

        assertThrows(ServiceException.class, () -> service.validate(user(), "wrong-pass-1"));

        verify(redis).increment(eq(CacheConstants.PWD_ERR_CNT_KEY + "alice"), eq(CacheConstants.PASSWORD_LOCK_TIME),
                eq(TimeUnit.MINUTES));
        verify(redis, never()).setCacheObject(anyString(), any(), anyLong(), any(TimeUnit.class));
    }

    @Test
    void lockedAccountIsRejectedEvenWithCorrectPassword()
    {
        RedisService redis = mock(RedisService.class);
        // INCR 写入的计数读回可能是 Integer 也可能是 Long
        when(redis.<Number>getCacheObject(CacheConstants.PWD_ERR_CNT_KEY + "alice"))
                .thenReturn((long) CacheConstants.PASSWORD_MAX_RETRY_COUNT);
        SysPasswordService service = passwordService(redis);

        ServiceException e = assertThrows(ServiceException.class, () -> service.validate(user(), "right-pass-1"));
        assertTrue(e.getMessage().contains("锁定"), e.getMessage());
    }

    @Test
    void wechatRedirectOnlyAcceptsSiteRelativePaths()
    {
        assertEquals("/forum?id=1", WechatLoginService.safeRedirect("/forum?id=1"));
        assertEquals("", WechatLoginService.safeRedirect("//evil.example/x"));
        assertEquals("", WechatLoginService.safeRedirect("/\\evil.example"));
        assertEquals("", WechatLoginService.safeRedirect("https://evil.example"));
        assertEquals("", WechatLoginService.safeRedirect("javascript:alert(1)"));
        assertEquals("", WechatLoginService.safeRedirect(null));
    }

    private static SysPasswordService passwordService(RedisService redis)
    {
        SysPasswordService service = new SysPasswordService();
        ReflectionTestUtils.setField(service, "redisService", redis);
        ReflectionTestUtils.setField(service, "recordLogService", mock(SysRecordLogService.class));
        return service;
    }

    private static SysUser user()
    {
        SysUser user = new SysUser();
        user.setUserName("alice");
        user.setPassword(SecurityUtils.encryptPassword("right-pass-1"));
        return user;
    }
}
