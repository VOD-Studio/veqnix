package com.lxq.auth.service;

import com.lxq.auth.remote.RemoteVerificationMailService;
import com.lxq.common.core.constant.EmailVerificationConstants;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** 统一的注册、改密、换绑邮箱、找回密码邮箱验证码服务。 */
@Service
public class EmailVerificationService
{
    private static final Pattern EMAIL = Pattern.compile("^[\\w.%+-]+@[\\w-]+(?:\\.[\\w-]+)+$");
    /** 同一验证码允许的输错次数，达到即作废（需等冷却后重新获取） */
    static final int MAX_VERIFY_FAILURES = 5;
    private final SecureRandom random = new SecureRandom();
    private final RedisService redisService;
    private final RemoteVerificationMailService mailService;

    public EmailVerificationService(RedisService redisService, RemoteVerificationMailService mailService)
    {
        this.redisService = redisService;
        this.mailService = mailService;
    }

    public Map<String, Object> send(String rawEmail, String rawScene)
    {
        String email = normalizeEmail(rawEmail);
        String scene = EmailVerificationConstants.normalizeScene(rawScene);
        String cooldownKey = EmailVerificationConstants.cooldownKey(scene, email);
        if (Boolean.TRUE.equals(redisService.hasKey(cooldownKey)))
        {
            long seconds = Math.max(1L, redisService.getExpire(cooldownKey));
            throw new ServiceException("发送过于频繁，请 " + seconds + " 秒后再试");
        }

        String code = String.format("%06d", random.nextInt(1_000_000));
        R<Void> result = mailService.send(email, code, scene, SecurityConstants.INNER);
        if (result == null || R.isError(result))
        {
            throw new ServiceException(result == null ? "邮件服务暂不可用" : result.getMsg());
        }

        String codeKey = EmailVerificationConstants.codeKey(scene, email);
        redisService.setCacheObject(codeKey, code, EmailVerificationConstants.CODE_TTL_MINUTES, TimeUnit.MINUTES);
        // 新码重新计失败次数
        redisService.deleteObject(failKey(codeKey));
        redisService.setCacheObject(cooldownKey, Boolean.TRUE,
                EmailVerificationConstants.SEND_COOLDOWN_SECONDS, TimeUnit.SECONDS);
        return Map.of(
                "expiresIn", EmailVerificationConstants.CODE_TTL_MINUTES * 60,
                "resendIn", EmailVerificationConstants.SEND_COOLDOWN_SECONDS);
    }

    /**
     * 原子消费验证码。输错不删除正确验证码，但同一验证码累计输错 {@value #MAX_VERIFY_FAILURES} 次即作废：
     * 6 位数字码在 5 分钟有效期内若不限次数，匿名的找回密码接口可被穷举接管任意已绑定邮箱的账号。
     */
    public void verifyAndConsume(String rawEmail, String rawScene, String inputCode)
    {
        String email = normalizeEmail(rawEmail);
        String scene = EmailVerificationConstants.normalizeScene(rawScene);
        if (inputCode == null || !inputCode.matches("\\d{6}"))
        {
            throw new ServiceException("请输入 6 位邮箱验证码");
        }
        String key = EmailVerificationConstants.codeKey(scene, email);
        String stored = redisService.getCacheObject(key);
        if (stored == null)
        {
            throw new ServiceException("验证码已失效，请重新获取");
        }
        if (!MessageDigest.isEqual(stored.getBytes(StandardCharsets.UTF_8),
                inputCode.getBytes(StandardCharsets.UTF_8)))
        {
            long failures = redisService.increment(failKey(key), EmailVerificationConstants.CODE_TTL_MINUTES, TimeUnit.MINUTES);
            if (failures >= MAX_VERIFY_FAILURES)
            {
                redisService.deleteObject(key);
                redisService.deleteObject(failKey(key));
                throw new ServiceException("验证码错误次数过多已失效，请重新获取");
            }
            throw new ServiceException("邮箱验证码不正确");
        }
        String consumed = redisService.getAndDeleteCacheObject(key);
        redisService.deleteObject(failKey(key));
        if (consumed == null || !MessageDigest.isEqual(consumed.getBytes(StandardCharsets.UTF_8),
                inputCode.getBytes(StandardCharsets.UTF_8)))
        {
            throw new ServiceException("验证码已被使用，请重新获取");
        }
    }

    private static String failKey(String codeKey)
    {
        return codeKey + ":fail";
    }

    public String normalizeEmail(String rawEmail)
    {
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 50 || !EMAIL.matcher(email).matches())
        {
            throw new ServiceException("邮箱格式不正确");
        }
        return email;
    }
}
