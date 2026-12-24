package com.lxq.cloud.module.email.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** SMTP 凭据 AES-256-GCM 加密器；密钥仅从部署环境注入。 */
@Component
public class MailConfigCipher
{
    private static final int IV_LENGTH = 12;
    private final SecureRandom random = new SecureRandom();
    private final String configuredSecret;

    public MailConfigCipher(@Value("${mail.config-encryption-key:}") String configuredSecret)
    {
        this.configuredSecret = configuredSecret == null ? "" : configuredSecret.trim();
    }

    public String encrypt(String plaintext)
    {
        if (configuredSecret.isEmpty())
        {
            throw new IllegalStateException("未配置 MAIL_CONFIG_ENCRYPTION_KEY，不能保存 SMTP 凭据");
        }
        try
        {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] payload = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, payload, 0, iv.length);
            System.arraycopy(encrypted, 0, payload, iv.length, encrypted.length);
            return Base64.getEncoder().encodeToString(payload);
        }
        catch (Exception e)
        {
            throw new IllegalStateException("SMTP 凭据加密失败", e);
        }
    }

    private SecretKeySpec key() throws Exception
    {
        byte[] bytes = MessageDigest.getInstance("SHA-256")
                .digest(configuredSecret.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(bytes, "AES");
    }
}
