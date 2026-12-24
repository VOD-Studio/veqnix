package com.lxq.file;

import com.lxq.file.service.ImageVariants;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class ImageVariantsTest
{
    @TempDir Path root;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"webp", "jpg", "gif", "bmp", "png"})
    void handlesCommonFormatsAndReplacesStaleCache(String format) throws Exception
    {
        var variants = new ImageVariants(root.toString());
        var source = root.resolve("landscape." + format);
        assertTrue(ImageIO.write(new BufferedImage(1800, 900, BufferedImage.TYPE_INT_RGB), format, source.toFile()));
        var first = variants.render(source, "s", false);
        assertEquals(128, ImageIO.read(first.file().toFile()).getWidth());
        assertTrue(ImageIO.write(new BufferedImage(24, 24, BufferedImage.TYPE_INT_RGB), format, source.toFile()));
        var second = variants.render(source, "s", false);
        assertNotEquals(first.version(), second.version());
        assertEquals(24, ImageIO.read(second.file().toFile()).getWidth());
    }

    /** 依次为有损、有损带独立透明通道、无损三种编码，首帧均为红色，第二帧为蓝色。 */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "255, UklGRu4AAABXRUJQVlA4WAoAAAACAAAAJwAAEwAAQU5JTQYAAAAAAAAAAABBTk1GYgAAAAAAAAAAACcAABMAAGQAAAJWUDggSgAAANADAJ0BKigAFAA+bTaXSKQjIiElaACADYlnAND6gH4AArRcgxcMAAD+8JtD/+QXLC65Gv/8gP+QH/ID/+QH/5a0L0/y0YcUAAAAQU5NRlgAAAAAAAAAAAAnAAATAABkAAAAVlA4IEAAAAD0AgCdASooABQAPm0ukUiCVgAA2JZwB2AATE+hbBkiAAD++R3b//5Af/5Af/5Af/yA//4hd7Ic//IZaf8hgAAA",
        "128, UklGRgABAABXRUJQVlA4WAoAAAASAAAAJwAAEwAAQU5JTQYAAAAAAAAAAABBTk1GdAAAAAAAAAAAACcAABMAAGQAAAJBTFBICgAAAAEHUMCICERE/wNWUDggSgAAANADAJ0BKigAFAA+bTaXSKQjIiElaACADYlnAND6gH4AArRcgxcMAAD+8JtD/+QXLC65Gv/8gP+QH/ID/+QH/5a0L0/y0YcUAAAAQU5NRlgAAAAAAAAAAAAnAAATAABkAAAAVlA4IEAAAAD0AgCdASooABQAPm0ukUiCVgAA2JZwB2AATE+hbBkiAAD++R3b//5Af/5Af/5Af/yA//4hd7Ic//IZaf8hgAAA",
        "128, UklGRoQAAABXRUJQVlA4WAoAAAASAAAAJwAAEwAAQU5JTQYAAAAAAAAAAABBTk1GKAAAAAAAAAAAACcAABMAAGQAAAJWUDhMDwAAAC8nwAQQBxD9jwIGIqL/AQBBTk1GKAAAAAAAAAAAACcAABMAAGQAAABWUDhMDwAAAC8nwAQABxDR//4HIqL/AQA="
    })
    void animatedWebpPreviewShowsFirstFrame(int alpha, String encoded) throws Exception
    {
        Path source = root.resolve("animated.webp");
        Files.write(source, java.util.Base64.getDecoder().decode(encoded));
        var result = new ImageVariants(root.toString()).render(source, "m", false);
        assertEquals(40, result.width());
        assertEquals(20, result.height());
        int pixel = ImageIO.read(result.file().toFile()).getRGB(20, 10);
        assertEquals(alpha, pixel >>> 24, 3);
        assertTrue((pixel >> 16 & 255) > 200 && (pixel & 255) < 50, Integer.toHexString(pixel));
    }

    @Test
    void concurrentMissesOnlyGenerateOnceAndCannotResizeOtherVariants() throws Exception
    {
        var variants = new ImageVariants(root.toString());
        Path source = root.resolve("shared.png");
        ImageIO.write(new BufferedImage(1200, 700, BufferedImage.TYPE_INT_RGB), "png", source.toFile());
        var misses = new java.util.concurrent.atomic.AtomicInteger();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(6);
        try
        {
            var futures = pool.invokeAll(java.util.Collections.nCopies(12,
                    (java.util.concurrent.Callable<ImageVariants.Result>)
                        () -> variants.render(source, "l", false, misses::incrementAndGet)));
            for (var future : futures) assertFalse(variants.supports(future.get().file()));
            assertEquals(1, misses.get());
            assertEquals(960, ImageIO.read(futures.get(0).get().file().toFile()).getWidth());
        }
        finally
        {
            pool.shutdownNow();
        }
    }

    @Test
    void historicalPortraitKeepsOriginalAndReusesTransparentPreview() throws IOException
    {
        Path original = root.resolve("图 +.png");
        ImageIO.write(new BufferedImage(1000, 2000, BufferedImage.TYPE_INT_ARGB), "png", original.toFile());
        byte[] saved = Files.readAllBytes(original);
        var variants = new ImageVariants(root.toString());
        var result = variants.render(original, "m", false);
        assertEquals(1000, result.width());
        assertEquals(2000, result.height());
        assertNotEquals(original, result.file());
        BufferedImage preview = ImageIO.read(result.file().toFile());
        assertEquals(480, preview.getHeight());
        assertEquals(240, preview.getWidth());
        assertEquals(0, preview.getRGB(0, 0) >>> 24);
        var time = Files.getLastModifiedTime(result.file());
        assertEquals(result, variants.render(original, "m", false));
        assertEquals(time, Files.getLastModifiedTime(result.file()));
        assertArrayEquals(saved, Files.readAllBytes(original));
        variants.remove(original);
        assertFalse(Files.exists(result.file()));
        assertTrue(Files.exists(original));
    }
}
