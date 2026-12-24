package com.lxq.cloud.module.music.provider.netease;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NeteaseCryptoTest
{
    /** 与 kite（Go）及 chaunsin 实现共用的 eapi golden vector */
    @Test
    void eapiMatchesGoldenVector()
    {
        assertEquals("E556EA4892989E4A1B98043B56CD3C77C6DBE3D0261A0FA8ACF45E2882DBABFD13F52E05D9EF39C101A7A46DD0E0CD0979A2DD9CE30975861F6F4E86855FE00AD841C36BA90177218D0D8D32A54A0DC4",
                NeteaseCrypto.eapi("/test/url", "\"test value\""));
    }

    @Test
    void eapiDigestUsesApiPathForWireEapiPath()
    {
        // wire path /eapi/x 与 /api/x 的摘要路径相同 → 密文相同
        assertEquals(NeteaseCrypto.eapi("/eapi/song/like/get", "{}"), NeteaseCrypto.eapi("/api/song/like/get", "{}"));
    }

    @Test
    void weapiDeterministicWithFixedKeyAndWellFormed()
    {
        String data = "{\"ids\":\"[347230]\",\"level\":\"standard\"}";
        NeteaseCrypto.WeApi first = NeteaseCrypto.weapi(data, "4pC9LBtQ7yF2R8wX");
        NeteaseCrypto.WeApi second = NeteaseCrypto.weapi(data, "4pC9LBtQ7yF2R8wX");
        assertEquals(first, second);
        assertDoesNotThrow(() -> Base64.getDecoder().decode(first.params()));
        assertEquals(256, first.encSecKey().length());
        assertTrue(first.encSecKey().matches("[0-9a-f]{256}"));
    }

    @Test
    void weapiRandomKeyVaries()
    {
        assertNotEquals(NeteaseCrypto.weapi("{}").encSecKey(), NeteaseCrypto.weapi("{}").encSecKey());
    }
}
