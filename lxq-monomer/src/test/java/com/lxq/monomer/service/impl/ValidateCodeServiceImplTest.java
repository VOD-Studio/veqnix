package com.lxq.monomer.service.impl;

import com.lxq.common.core.constant.CacheConstants;
import com.lxq.common.core.exception.CaptchaException;
import com.lxq.common.redis.service.RedisService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ValidateCodeServiceImplTest
{
    @Test
    void captchaIsConsumedAtomicallySoItCannotBeReplayed()
    {
        RedisService redis = mock(RedisService.class);
        when(redis.<String>getAndDeleteCacheObject(CacheConstants.CAPTCHA_CODE_KEY + "u1")).thenReturn("7", (String) null);
        ValidateCodeServiceImpl service = new ValidateCodeServiceImpl();
        ReflectionTestUtils.setField(service, "redisService", redis);

        assertDoesNotThrow(() -> service.checkCaptcha("7", "u1"));
        assertThrows(CaptchaException.class, () -> service.checkCaptcha("7", "u1"), "同一验证码不能再用");
        verify(redis, never()).getCacheObject(anyString());
    }
}
