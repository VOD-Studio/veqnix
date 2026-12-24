package com.lxq.common.core.constant;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * 门户邮箱验证码约定。
 *
 * <p>认证中心统一发送验证码；认证中心消费注册/找回验证码，系统服务消费改密/换绑邮箱验证码；
 * 两个服务通过这组稳定的 Redis key 约定共享一次性校验状态。</p>
 */
public final class EmailVerificationConstants
{
    public static final long CODE_TTL_MINUTES = 5L;
    public static final long SEND_COOLDOWN_SECONDS = 60L;

    public static final String SCENE_REGISTER = "REGISTER";
    public static final String SCENE_RESET_PASSWORD = "RESET_PASSWORD";
    public static final String SCENE_CHANGE_PASSWORD = "CHANGE_PASSWORD";
    public static final String SCENE_CHANGE_EMAIL = "CHANGE_EMAIL";
    public static final String SCENE_SUBSCRIBE = "SUBSCRIBE";
    public static final String SCENE_BIND_EMAIL = "BIND_EMAIL";
    public static final String SCENE_UNBIND_WECHAT = "UNBIND_WECHAT";

    private static final String CODE_PREFIX = "portal:email-code:";
    private static final String COOLDOWN_PREFIX = "portal:email-code-cooldown:";

    private EmailVerificationConstants()
    {
    }

    public static String codeKey(String scene, String email)
    {
        return CODE_PREFIX + normalizeScene(scene) + ":" + emailDigest(email);
    }

    public static String cooldownKey(String scene, String email)
    {
        return COOLDOWN_PREFIX + normalizeScene(scene) + ":" + emailDigest(email);
    }

    public static String normalizeScene(String scene)
    {
        String value = scene == null ? "" : scene.trim().toUpperCase(Locale.ROOT);
        if (!SCENE_REGISTER.equals(value)
                && !SCENE_RESET_PASSWORD.equals(value)
                && !SCENE_CHANGE_PASSWORD.equals(value)
                && !SCENE_CHANGE_EMAIL.equals(value)
                && !SCENE_SUBSCRIBE.equals(value)
                && !SCENE_BIND_EMAIL.equals(value)
                && !SCENE_UNBIND_WECHAT.equals(value))
        {
            throw new IllegalArgumentException("不支持的验证码场景");
        }
        return value;
    }

    private static String emailDigest(String email)
    {
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        try
        {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest)
            {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        }
        catch (Exception e)
        {
            throw new IllegalStateException("无法生成验证码缓存键", e);
        }
    }
}
