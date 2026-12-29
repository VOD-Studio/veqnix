package com.lxq.file.utils;

import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnimatedPngTest
{
    @Test
    void onlyMultipleFramesBeforePixelDataAreAnimated() throws Exception
    {
        assertTrue(FileUploadUtils.animatedPng(header("acTL", 4)));
        assertFalse(FileUploadUtils.animatedPng(header("acTL", 1)));
        assertFalse(FileUploadUtils.animatedPng(header("IDAT", 4)));
    }

    private MockMultipartFile header(String chunk, int frames)
    {
        ByteBuffer bytes = ByteBuffer.allocate(53);
        bytes.putLong(0x89504E470D0A1A0AL).putInt(13).putInt(0x49484452);
        bytes.position(33);
        bytes.putInt(8).put(chunk.getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(frames);
        return new MockMultipartFile("file", "motion.png", "image/png", bytes.array());
    }
}
