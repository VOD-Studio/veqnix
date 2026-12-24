package com.lxq.cloud.module.music.service;

import com.lxq.cloud.module.music.provider.MusicCredential;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MusicCredentialCipherTest
{
    private final MusicCredentialCipher cipher = new MusicCredentialCipher("unit-test-credential-passphrase");

    @Test
    void roundTripWithRandomIv()
    {
        MusicCredential credential = new MusicCredential("MUSIC_U=abc; __csrf=def");
        String first = cipher.encrypt(credential);
        String second = cipher.encrypt(credential);
        assertTrue(first.startsWith("v1:"));
        assertFalse(first.contains("MUSIC_U"), "密文不含明文");
        assertNotEquals(first, second, "每次随机 IV");
        assertEquals(credential, cipher.decrypt(first));
    }

    @Test
    void wrongKeyOrTamperedFailsClosed()
    {
        String stored = cipher.encrypt(new MusicCredential("MUSIC_U=abc"));
        assertThrows(ServiceException.class, () -> new MusicCredentialCipher("another-passphrase-123456").decrypt(stored));
        char last = stored.charAt(stored.length() - 2);
        String tampered = stored.substring(0, stored.length() - 2) + (last == 'A' ? 'B' : 'A') + stored.charAt(stored.length() - 1);
        assertThrows(ServiceException.class, () -> cipher.decrypt(tampered));
        assertThrows(ServiceException.class, () -> cipher.decrypt("plain"));
    }

    @Test
    void missingKeyDisablesBinding()
    {
        MusicCredentialCipher none = new MusicCredentialCipher("");
        assertFalse(none.available());
        assertThrows(ServiceException.class, () -> none.encrypt(new MusicCredential("x")));
        assertFalse(new MusicCredentialCipher("short").available(), "口令过短视为未配置");
    }

    @Test
    void credentialToStringNeverLeaks()
    {
        assertFalse(new MusicCredential("MUSIC_U=secret").toString().contains("secret"));
    }
}
