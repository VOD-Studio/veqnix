package com.lxq.file.service;

import com.drew.imaging.jpeg.JpegMetadataReader;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.luciad.imageio.webp.WebPReadParam;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** 解码首帧，采样后再按最长边等比缩放。 */
final class ImageScaler
{
    record Dimensions(int width, int height) {}

    static Dimensions write(Path source, int edge, Path output) throws IOException
    {
        if (Files.size(source) > 50L * 1024 * 1024) throw new IOException("图片文件过大");
        try (ImageInputStream input = ImageIO.createImageInputStream(source.toFile()))
        {
            if (input == null) throw new IOException("无法读取图片");
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("图片损坏或格式不支持");
            ImageReader reader = readers.next();
            try
            {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                boolean jpeg = "JPEG".equalsIgnoreCase(reader.getFormatName());
                if (width <= 0 || height <= 0 || (long) width * height > (jpeg ? 120_000_000L : 40_000_000L))
                {
                    throw new IOException("图片像素超出范围");
                }
                int longest = Math.max(width, height);
                int sample = Math.max(1, longest / (edge * 2));
                var param = reader.getDefaultReadParam();
                double scale = Math.min(1, (double) edge / longest);
                int w = Math.max(1, (int) Math.round(width * scale));
                int h = Math.max(1, (int) Math.round(height * scale));
                // WebP 的原生解码器忽略 ImageIO 通用采样参数，需单独指定输出尺寸。
                if (param instanceof WebPReadParam webp)
                {
                    webp.setUseScaling(scale < 1);
                    webp.setScaledWidth(w);
                    webp.setScaledHeight(h);
                }
                else
                {
                    param.setSourceSubsampling(sample, sample, 0, 0);
                }
                BufferedImage decoded = reader.read(0, param);
                int orientation = jpeg ? orientation(source) : 1;
                boolean swap = orientation >= 5 && orientation <= 8;
                BufferedImage target = new BufferedImage(swap ? h : w, swap ? w : h,
                        decoded.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
                Graphics2D g = target.createGraphics();
                try
                {
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    g.transform(transform(orientation, w, h));
                    g.drawImage(decoded, 0, 0, w, h, null);
                }
                finally
                {
                    g.dispose();
                    decoded.flush();
                }
                if (!ImageIO.write(target, "webp", output.toFile())) throw new IOException("WebP 编码器不可用");
                return new Dimensions(swap ? height : width, swap ? width : height);
            }
            finally
            {
                reader.dispose();
            }
        }
        catch (RuntimeException | LinkageError e)
        {
            throw new IOException("图片解码或编码失败", e);
        }
    }

    private static int orientation(Path path)
    {
        try
        {
            var exif = JpegMetadataReader.readMetadata(path.toFile()).getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (exif != null) return exif.getInt(ExifIFD0Directory.TAG_ORIENTATION);
        }
        catch (Exception ignored) { /* 无方向信息或元数据不完整，仍可以生成预览。 */ }
        return 1;
    }

    private static AffineTransform transform(int code, int w, int h)
    {
        return switch (code)
        {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
        };
    }
}
