package com.lxq.cloud.module.music.service;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MusicStreamSignerTest
{
    private final MusicStreamSigner signer = new MusicStreamSigner("unit-test-signing-key-0123456789", 6);

    @Test
    void issuedPathVerifies()
    {
        Map<String, String> query = query(signer.streamPath("347230", 42L));
        long exp = Long.parseLong(query.get("exp"));
        assertEquals("42", query.get("u"));
        assertTrue(signer.verify("347230", 42L, exp, query.get("sig")));
    }

    @Test
    void batchSignaturesVerifyForEachSongAndUser()
    {
        Function<String, String> paths = signer.streamPathSigner(42L);
        Map<String, String> first = query(paths.apply("347230"));
        Map<String, String> second = query(paths.apply("347231"));
        long exp = Long.parseLong(first.get("exp"));

        assertEquals(first.get("exp"), second.get("exp"));
        assertTrue(signer.verify("347230", 42L, exp, first.get("sig")));
        assertTrue(signer.verify("347231", 42L, exp, second.get("sig")));
        assertFalse(signer.verify("347231", 42L, exp, first.get("sig")));
        assertFalse(signer.verify("347231", 0L, exp, second.get("sig")));
    }

    @Test
    void signatureBindsSongUserAndExpiry()
    {
        Map<String, String> query = query(signer.streamPath("347230", 42L));
        long exp = Long.parseLong(query.get("exp"));
        String sig = query.get("sig");
        assertFalse(signer.verify("347231", 42L, exp, sig), "换歌曲");
        assertFalse(signer.verify("347230", 0L, exp, sig), "冒充匿名/他人身份");
        assertFalse(signer.verify("347230", 42L, exp + 1, sig), "篡改过期时间");
        assertFalse(signer.verify("347230", 42L, exp, null));
    }

    @Test
    void expiredLinkRejected()
    {
        long past = System.currentTimeMillis() / 1000 - 1;
        assertTrue(signer.expired(past));
        assertFalse(signer.verify("1", 0L, past, signer.sign("1", 0L, past)));
    }

    @Test
    void blankKeyFallsBackToRandomPerInstance()
    {
        MusicStreamSigner a = new MusicStreamSigner("", 6);
        MusicStreamSigner b = new MusicStreamSigner("short", 6);
        assertNotEquals(a.sign("1", 0L, 100L), b.sign("1", 0L, 100L));
    }

    private static Map<String, String> query(String path)
    {
        assertTrue(path.startsWith("/api/music/stream/"));
        Map<String, String> map = new LinkedHashMap<>();
        for (String pair : path.substring(path.indexOf('?') + 1).split("&"))
        {
            String[] kv = pair.split("=", 2);
            map.put(kv[0], kv[1]);
        }
        return map;
    }
}
