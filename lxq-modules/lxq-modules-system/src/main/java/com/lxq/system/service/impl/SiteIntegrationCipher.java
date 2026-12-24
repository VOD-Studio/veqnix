package com.lxq.system.service.impl;

import com.lxq.common.core.exception.ServiceException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 后台集成配置密文加解密器（AES-256-GCM，随机 12 字节 IV，密文格式 "v1:" + base64(iv || ciphertext || tag)）。
 *
 * <p>主密钥仅从环境变量 {@code APP_CONFIG_ENCRYPTION_KEY}（或 {@code security.config-encryption-key}）读取，
 * 绝不写入数据库。未配置主密钥时可正常读写非敏感站点项，保存任何敏感密钥将被拒绝。</p>
 */
@Component
public class SiteIntegrationCipher
{
    private static final String PREFIX = "v1:";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    @Autowired
    public SiteIntegrationCipher(
            @Value("${security.config-encryption-key:${APP_CONFIG_ENCRYPTION_KEY:}}") String passphrase)
    {
        this.key = passphrase == null || passphrase.strip().length() < 16
                ? null
                : new SecretKeySpec(sha256(passphrase.strip()), "AES");
    }

    public boolean available()
    {
        return key != null;
    }

    public String encrypt(String plaintext)
    {
        if (key == null)
        {
            throw new ServiceException("未配置环境变量 APP_CONFIG_ENCRYPTION_KEY（至少 16 位字符），暂不能在后台保存敏感密钥");
        }
        try
        {
            byte[] iv = new byte[IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] payload = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
            return PREFIX + Base64.getEncoder().encodeToString(payload);
        }
        catch (GeneralSecurityException e)
        {
            throw new IllegalStateException("集成凭据加密失败", e);
        }
    }

    public String decrypt(String stored)
    {
        if (stored == null || stored.isEmpty())
        {
            return "";
        }
        if (key == null)
        {
            throw new IllegalStateException("未配置 APP_CONFIG_ENCRYPTION_KEY，无法解密已存凭据");
        }
        if (!stored.startsWith(PREFIX))
        {
            throw new IllegalStateException("集成凭据密文格式无效");
        }
        try
        {
            byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            if (all.length <= IV_LENGTH)
            {
                throw new IllegalStateException("集成凭据密文损坏");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, IV_LENGTH));
            byte[] plain = cipher.doFinal(all, IV_LENGTH, all.length - IV_LENGTH);
            return new String(plain, StandardCharsets.UTF_8);
        }
        catch (GeneralSecurityException | IllegalArgumentException e)
        {
            throw new IllegalStateException("集成凭据无法解密（APP_CONFIG_ENCRYPTION_KEY 是否已变更？）", e);
        }
    }

    private static byte[] sha256(String text)
    {
        try
        {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        }
        catch (GeneralSecurityException e)
        {
            throw new IllegalStateException(e);
        }
    }
}
