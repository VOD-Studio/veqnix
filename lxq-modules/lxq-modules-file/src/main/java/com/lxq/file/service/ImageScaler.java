package com.lxq.file.service;

import com.drew.imaging.jpeg.JpegMetadataReader;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.luciad.imageio.webp.WebPReadParam;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** 解码首帧，采样后再按最长边等比缩放。 */
final class ImageScaler
{
    record Dimensions(int width, int height) {}

    static Dimensions write(Path source, int edge, Path output) throws IOException
    {
        if (Files.size(source) > 50L * 1024 * 1024) throw new IOException("图片文件过大");
        try (ImageInputStream input = open(source))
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

    /** WebP 解码器不支持动画，动态图先取出首帧，重新封装成静态 WebP 再解码。 */
    private static ImageInputStream open(Path source) throws IOException
    {
        ImageInputStream input = ImageIO.createImageInputStream(source.toFile());
        if (input == null) return null;
        try
        {
            byte[] frame = firstWebpFrame(input);
            if (frame == null)
            {
                // 其他解码器按默认的大端读取，字节序要和位置一起复原。
                input.setByteOrder(ByteOrder.BIG_ENDIAN);
                input.seek(0);
                return input;
            }
            input.close();
            return new MemoryCacheImageInputStream(new ByteArrayInputStream(frame));
        }
        catch (IOException | RuntimeException e)
        {
            input.close();
            throw e;
        }
    }

    /** 不是动态 WebP 时返回空。 */
    private static byte[] firstWebpFrame(ImageInputStream input) throws IOException
    {
        long length = input.length();
        input.setByteOrder(ByteOrder.LITTLE_ENDIAN);
        if (length < 30 || !"RIFF".equals(fourCc(input))) return null;
        input.readInt();
        if (!"WEBP".equals(fourCc(input))) return null;
        while (input.getStreamPosition() + 8 <= length)
        {
            String type = fourCc(input);
            long size = input.readUnsignedInt();
            long start = input.getStreamPosition();
            if (size > length - start) return null;
            if ("ANMF".equals(type)) return size <= 16 ? null : staticWebp(input, (int) size);
            input.seek(start + size + (size & 1));
        }
        return null;
    }

    private static byte[] staticWebp(ImageInputStream input, int size) throws IOException
    {
        // 帧头 16 字节：位置和宽高各 3 字节，随后是时长与标志。宽高与 VP8X 同样存减一后的值。
        byte[] header = new byte[16];
        input.readFully(header);
        byte[] data = new byte[size - header.length];
        input.readFully(data);
        // 独立的透明通道必须配合 VP8X 才能被解码器识别。
        boolean alpha = data.length >= 4 && "ALPH".equals(new String(data, 0, 4, StandardCharsets.US_ASCII));
        ByteBuffer out = ByteBuffer.allocate(12 + (alpha ? 18 : 0) + data.length).order(ByteOrder.LITTLE_ENDIAN);
        out.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(out.capacity() - 8);
        out.put("WEBP".getBytes(StandardCharsets.US_ASCII));
        if (alpha) out.put("VP8X".getBytes(StandardCharsets.US_ASCII)).putInt(10).putInt(0x10).put(header, 6, 6);
        return out.put(data).array();
    }

    private static String fourCc(ImageInputStream input) throws IOException
    {
        byte[] value = new byte[4];
        input.readFully(value);
        return new String(value, StandardCharsets.US_ASCII);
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
