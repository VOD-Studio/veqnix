package com.lxq.cloud.module.music.provider;

import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MusicIdTest
{
    @Test
    void bareIdIsNeteaseAndOthersArePrefixed()
    {
        assertEquals(new MusicId("netease", "347230"), MusicId.parse("347230"));
        assertEquals(new MusicId("qq", "002Abc_9"), MusicId.parse("qq:002Abc_9"));
        assertEquals("347230", MusicId.format("netease", "347230"));
        assertEquals("kugou:ABCDEF", MusicId.format("kugou", "ABCDEF"));
        assertEquals("qq:x1", MusicId.parse("qq:x1").toString());
    }

    @Test
    void rejectsMalformed()
    {
        for (String bad : new String[] { "", "  ", "a/b", "QQ:1", "qq:", ":1", "q:1", "qq:a b", "netease:../x" })
        {
            assertThrows(ServiceException.class, () -> MusicId.parse(bad), bad);
        }
    }
}
