package com.lxq.cloud.module.music.service;

import com.lxq.cloud.module.music.config.MusicProperties;
import com.lxq.cloud.module.music.provider.MusicCredential;
import com.lxq.common.core.exception.ServiceException;
import org.springframework.beans.factory.annotation.Autowired;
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
 * 平台凭据加密（AES-256-GCM，随机 12 字节 IV，密文格式 "v1:" + base64(iv||ciphertext||tag)）。
 *
 * <p>密钥 = SHA-256(music.credential-key)，只在服务端环境变量里；数据库泄漏时 cookie 不可直接使用。
 * 未配置密钥时 {@link #available()} 为 false，绑定入口直接拒绝。</p>
 *
 * @author lxq
 */
@Component
public class MusicCredentialCipher
{
    private static final String PREFIX = "v1:";

    private static final int IV_LENGTH = 12;

    private static final int TAG_BITS = 128;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    @Autowired
    public MusicCredentialCipher(MusicProperties properties)
    {
        this(properties.getCredentialKey());
    }

    MusicCredentialCipher(String passphrase)
    {
        this.key = passphrase == null || passphrase.strip().length() < 16 ? null
                : new SecretKeySpec(sha256(passphrase.strip()), "AES");
    }

    public boolean available()
    {
        return key != null;
    }

    public String encrypt(MusicCredential credential)
    {
        requireKey();
        try
        {
            byte[] iv = new byte[IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(credential.value().getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + encrypted.length)
                    .put(iv).put(encrypted).array());
        }
        catch (GeneralSecurityException e)
        {
            throw new IllegalStateException("凭据加密失败", e);
        }
    }

    /** 密钥变更或数据损坏时抛业务异常（调用方按凭据失效处理，提示重新扫码） */
    public MusicCredential decrypt(String stored)
    {
        requireKey();
        if (stored == null || !stored.startsWith(PREFIX))
        {
            throw new ServiceException("平台凭据格式无效，请重新扫码绑定");
        }
        try
        {
            byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, IV_LENGTH));
            byte[] plain = cipher.doFinal(all, IV_LENGTH, all.length - IV_LENGTH);
            return new MusicCredential(new String(plain, StandardCharsets.UTF_8));
        }
        catch (GeneralSecurityException | IllegalArgumentException e)
        {
            throw new ServiceException("平台凭据无法解密（加密密钥已变更？），请重新扫码绑定");
        }
    }

    private void requireKey()
    {
        if (key == null)
        {
            throw new ServiceException("云音乐未配置凭据加密密钥（music.credential-key），暂不能绑定平台账号");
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
