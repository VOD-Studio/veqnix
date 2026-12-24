package com.lxq.cloud.module.music.service;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MusicQrRendererTest
{
    @Test
    void renderedQrDecodesBackToLoginUrl() throws Exception
    {
        String url = "https://music.163.com/login?codekey=7b2f9a1c-0d4e-4c8b-9a51-3e2f1d0c9b8a";
        String dataUrl = MusicQrRenderer.toDataUrl(url);
        assertTrue(dataUrl.startsWith("data:image/png;base64,"));

        byte[] png = Base64.getDecoder().decode(dataUrl.substring("data:image/png;base64,".length()));
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        int[] pixels = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(
                new RGBLuminanceSource(image.getWidth(), image.getHeight(), pixels)));
        assertEquals(url, new QRCodeReader().decode(bitmap).getText());
    }
}
