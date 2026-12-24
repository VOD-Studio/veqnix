package com.lxq.file.service;

import com.lxq.common.core.event.PublicImageStored;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ImageMaintenance implements AutoCloseable
{
    private static final Logger log = LoggerFactory.getLogger(ImageMaintenance.class);
    private final ImageVariants variants;
    private final ImageIndex index;
    private record Change(Path source, boolean deleted) {}
    private final ArrayBlockingQueue<Change> changes = new ArrayBlockingQueue<>(1024);
    private final AtomicBoolean rescan = new AtomicBoolean();
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "image-maintenance");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private volatile boolean running;
    private volatile boolean updating;
    private volatile boolean paused;
    private volatile long processed;
    private volatile long planned;
    private volatile String lastError = "";

    public ImageMaintenance(ImageVariants variants, JdbcTemplate jdbc)
    {
        this.variants = variants;
        index = new ImageIndex(jdbc);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start()
    {
        scan();
        worker.scheduleWithFixedDelay(this::drain, 100, 100, TimeUnit.MILLISECONDS);
    }

    /** 业务线程只登记路径，不查库、不等待解码。队列满时合并为一次补扫。 */
    public void uploaded(Path source) { enqueue(source, false); }
    public void requested(Path source) { enqueue(source, false); }
    public void deleted(Path source) { enqueue(source, true); }

    @EventListener
    public void onImageStored(PublicImageStored event)
    {
        uploaded(event.source().toAbsolutePath().normalize());
    }

    private void enqueue(Path source, boolean deleted)
    {
        if (source == null || !source.startsWith(variants.root()) || !source.equals(source.normalize())) return;
        if (!changes.offer(new Change(source, deleted))) rescan.set(true);
    }

    private void drain()
    {
        if (paused || worker.isShutdown() || (changes.isEmpty() && !rescan.get())) return;
        updating = true;
        try
        {
            if (rescan.getAndSet(false) && !scan()) rescan.set(true);
            for (int i = 0; i < 8 && !paused; i++)
            {
                if (!processChange()) break;
            }
        }
        catch (RuntimeException ex)
        {
            lastError = "图片索引更新失败，请检查存储和数据库后重新扫描";
            log.warn(lastError, ex);
        }
        finally
        {
            updating = false;
        }
    }

    private boolean processChange()
    {
        Change change = changes.poll();
        if (change == null) return false;
        Path source = change.source();
        String path = relative(source);
        if (change.deleted() && Files.notExists(source))
        {
            index.remove(path);
            return true;
        }
        if (!variants.supports(source)) return true;
        // 已入计划的路径由原任务读取最新文件，避免重复处理或提前清掉重建标记。
        if (running && index.pending(path)) return true;
        index.discover(path, 0);
        process(new ImageIndex.Work(path, false));
        return true;
    }

    private String relative(Path source)
    {
        return variants.root().relativize(source).toString().replace('\\', '/');
    }

    public void pause() { paused = true; }
    public void resume() { paused = false; }

    private enum Mode { SCAN, RETRY, REBUILD }

    public boolean scan() { return submit(Mode.SCAN); }
    public boolean retry() { return submit(Mode.RETRY); }
    public boolean rebuild() { return submit(Mode.REBUILD); }

    private synchronized boolean submit(Mode mode)
    {
        if (running || worker.isShutdown()) return false;
        processed = planned = 0;
        lastError = "";
        running = true;
        worker.execute(() -> run(mode));
        return true;
    }

    private void run(Mode mode)
    {
        try
        {
            if (Files.notExists(variants.root())) return;
            if (mode != Mode.RETRY) discover();
            planned = index.plan(mode == Mode.RETRY, mode == Mode.REBUILD);
            List<ImageIndex.Work> batch;
            while (!(batch = index.next()).isEmpty())
            {
                for (var item : batch)
                {
                    Thread.sleep(25);
                    awaitResume();
                    processChange();
                    process(item);
                    processed++;
                }
            }
            processed = planned;
        }
        catch (InterruptedException ex)
        {
            Thread.currentThread().interrupt();
        }
        catch (IOException | RuntimeException ex)
        {
            if (worker.isShutdown()) return;
            lastError = "扫描中断，请检查图片目录和索引数据库后重新扫描";
            log.warn(lastError, ex);
        }
        finally
        {
            running = false;
        }
    }

    private void awaitResume() throws IOException
    {
        try
        {
            while (paused) Thread.sleep(100);
        }
        catch (InterruptedException ex)
        {
            Thread.currentThread().interrupt();
            throw new IOException("任务停止", ex);
        }
    }

    private void discover() throws IOException
    {
        Path root = variants.root();
        Files.walkFileTree(root, new SimpleFileVisitor<>()
        {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
            {
                if (!dir.equals(root) && (dir.getFileName().toString().startsWith(".")
                        || dir.getFileName().toString().equalsIgnoreCase("stickers")))
                    return FileVisitResult.SKIP_SUBTREE;
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException ex) throws IOException
            {
                if (file.equals(root)) throw ex;
                lastError = "部分目录或文件不可读，请检查上传目录权限";
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException
            {
                if (worker.isShutdown()) return FileVisitResult.TERMINATE;
                awaitResume();
                if (attrs.isRegularFile() && variants.supports(file))
                    index.discover(relative(file), attrs.size());
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void process(ImageIndex.Work item)
    {
        Path source = variants.root().resolve(item.path());
        if (!variants.supports(source))
        {
            if (Files.notExists(source)) missingSource(item.path(), source);
            else index.remove(item.path());
            return;
        }
        try
        {
            generate(item, source);
        }
        catch (IOException ex)
        {
            if (worker.isShutdown()) return;
            long bytes;
            try
            {
                bytes = variants.supports(source) ? Files.size(source) : 0;
            }
            catch (IOException ignored)
            {
                bytes = 0;
            }
            if (bytes == 0 && Files.notExists(source))
            {
                missingSource(item.path(), source);
                return;
            }
            // 文件系统异常可能携带服务器绝对路径，只向管理端显示受控的错误描述。
            String message = switch (String.valueOf(ex.getMessage()))
            {
                case "图片文件过大", "无法读取图片", "图片损坏或格式不支持", "图片像素超出范围",
                     "WebP 编码器不可用", "图片解码或编码失败", "生成期间原图有更新" -> ex.getMessage();
                default -> "图片读写失败，请检查原图和缓存目录";
            };
            fail(item.path(), source, bytes, message);
        }
    }

    private void missingSource(String path, Path source)
    {
        try
        {
            variants.remove(source);
            index.absent(path);
        }
        catch (IOException ex)
        {
            fail(path, source, 0, "清理已删除原图的缩略图失败");
        }
    }

    private void fail(String path, Path source, long bytes, String message)
    {
        index.fail(path, bytes, message, variants.cachedBytes(source, "s"),
                variants.cachedBytes(source, "m"), variants.cachedBytes(source, "l"));
    }

    private void generate(ImageIndex.Work item, Path source) throws IOException
    {
        var medium = variants.render(source, "m", item.force());
        var small = variants.render(source, "s", item.force());
        var large = variants.render(source, "l", item.force());
        long bytes = Files.size(source);
        String version = ImageVariants.version(source);
        if (!version.equals(small.version()) || !version.equals(medium.version()) || !version.equals(large.version()))
            throw new IOException("生成期间原图有更新");
        index.save(item.path(), bytes, large, Files.size(small.file()), Files.size(medium.file()), Files.size(large.file()));
    }

    public record Failure(String path, String error) {}
    public record Status(boolean running, boolean paused, long total, long completed, long failed, long missing, long absent,
                         long originalBytes, long sBytes, long mBytes, long lBytes, List<Failure> errors,
                         long processed, long planned, String lastError) {}

    public Status status()
    {
        var t = index.totals();
        long missing = t.total() - t.completed() - t.failed() - t.absent();
        return new Status(running || updating || !changes.isEmpty() || rescan.get(), paused, t.total(), t.completed(), t.failed(), missing, t.absent(),
                t.original(), t.small(), t.medium(), t.large(), index.errors(), processed, planned, lastError);
    }

    @Override
    public synchronized void close()
    {
        worker.shutdownNow();
        try
        {
            worker.awaitTermination(3, TimeUnit.SECONDS);
        }
        catch (InterruptedException ex)
        {
            Thread.currentThread().interrupt();
        }
    }
}
