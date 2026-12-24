package com.lxq.file.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 公开上传文件的派生图。缓存命中不查数据库，磁盘元数据用于重启后校验源版本。 */
@Service
public class ImageVariants
{
    private static final Map<String, Integer> EDGES = Map.of("s", 128, "m", 480, "l", 960);
    private static final Set<String> EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif", "webp", "bmp");
    private final Path root;
    private final Object[] locks = new Object[128];
    private final Semaphore decoders = new Semaphore(2, true);

    public ImageVariants(@Value("${file.path}") String rootPath)
    {
        root = Path.of(rootPath).toAbsolutePath().normalize();
        Arrays.setAll(locks, i -> new Object());
    }

    public Path root() { return root; }

    public static boolean validSize(String size) { return EDGES.containsKey(size); }

    /** 单档失败后仍统计已经落盘的其他规格。 */
    public long cachedBytes(Path source, String size)
    {
        if (!validSize(size) || !validLocation(source)) return 0;
        try
        {
            Path file = cache(source, size);
            return Files.isRegularFile(file) ? Files.size(file) : 0;
        }
        catch (IOException ignored)
        {
            return 0;
        }
    }

    public record Result(Path file, int width, int height, String version) {}

    public boolean supports(Path source)
    {
        if (!validLocation(source) || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) return false;
        String name = source.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 && EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private boolean validLocation(Path source)
    {
        if (!source.startsWith(root) || !source.equals(source.normalize()) || source.equals(root)) return false;
        Path relative = root.relativize(source);
        if (relative.startsWith("stickers")) return false;
        for (Path part : relative)
        {
            if (part.toString().startsWith(".")) return false;
        }
        return noLinks(source);
    }

    private boolean noLinks(Path path)
    {
        for (Path p = path; !p.equals(root); p = p.getParent())
        {
            if (Files.isSymbolicLink(p)) return false;
        }
        return true;
    }

    private Path cache(Path source, String size) throws IOException
    {
        Path file = root.resolve(".thumbs/v2").resolve(size).resolve(root.relativize(source) + ".webp");
        if (!noLinks(file)) throw new IOException("无效的缩略图目录");
        return file;
    }

    private Object lock(Path path)
    {
        return locks[Math.floorMod(path.hashCode(), locks.length)];
    }

    public static String version(Path source) throws IOException
    {
        return Files.getLastModifiedTime(source).toMillis() + "-" + Files.size(source);
    }

    public Result render(Path source, String size, boolean force) throws IOException
    {
        return render(source, size, force, () -> {});
    }

    public Result render(Path source, String size, boolean force, Runnable onGenerated) throws IOException
    {
        Integer edge = EDGES.get(size);
        if (edge == null) throw new IllegalArgumentException("无效的压缩规格");
        if (!supports(source)) throw new NoSuchFileException("无效的图片路径");
        synchronized (lock(source))
        {
            Path file = cache(source, size);
            Path marker = Path.of(file + ".meta");
            String stamp = version(source);
            if (!force && Files.isRegularFile(file) && Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
                    && Files.size(marker) < 128 && Files.size(file) > 0)
            {
                String[] parts = Files.readString(marker).split(" ");
                if (parts.length == 3 && stamp.equals(parts[0]))
                {
                    try
                    {
                        return new Result(file, Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), stamp);
                    }
                    catch (NumberFormatException ignored) { /* 中断写入的旧标记按缓存缺失处理 */ }
                }
            }

            Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(file.getParent(), "image-", ".tmp");
            try
            {
                decoders.acquire();
                ImageScaler.Dimensions dimensions;
                try
                {
                    dimensions = ImageScaler.write(source, edge, temp);
                }
                finally
                {
                    decoders.release();
                }
                if (!stamp.equals(version(source))) throw new IOException("生成期间原图有更新");
                Files.deleteIfExists(marker);
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                Files.writeString(marker, stamp + " " + dimensions.width() + " " + dimensions.height(),
                        StandardOpenOption.CREATE_NEW);
                onGenerated.run();
                return new Result(file, dimensions.width(), dimensions.height(), stamp);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                throw new IOException("缩略图生成中断", e);
            }
            finally
            {
                Files.deleteIfExists(temp);
            }
        }
    }

    public void remove(Path source) throws IOException
    {
        if (!validLocation(source)) return;
        synchronized (lock(source))
        {
            for (String size : EDGES.keySet())
            {
                Path file = cache(source, size);
                Files.deleteIfExists(file);
                Files.deleteIfExists(Path.of(file + ".meta"));
            }
        }
    }
}
