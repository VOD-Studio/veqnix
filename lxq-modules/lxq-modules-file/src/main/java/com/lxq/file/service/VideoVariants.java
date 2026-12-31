package com.lxq.file.service;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/** 只处理公开上传目录中的本地视频。派生文件在静态目录外，必须通过原文件校验才能读取。 */
@Service
public class VideoVariants {
    private static final Logger log = LoggerFactory.getLogger(VideoVariants.class);
    private static final Set<String> TYPES = Set.of("mp4", "webm", "mov", "mkv", "avi", "m4v", "ogv", "ogg");
    private static final String FORMATS = "mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,avi,ogg";
    private final Path root;
    private final Path cache;
    private final Set<Path> pending = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(128), task -> daemon(task, "video-encode"));
    private final Thread history = daemon(this::backfill, "video-history");

    public VideoVariants(ImageVariants images) {
        root = images.root();
        cache = root.resolveSibling(root.getFileName() + "-video-v1");
    }

    private static Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    public record Info(String version, boolean cover, boolean smooth, boolean processing, int duration) {}

    public Path source(String relative) throws IOException {
        if (relative.isBlank() || relative.contains("\\") || relative.contains(":") || relative.startsWith("/"))
            throw new NoSuchFileException("Invalid video");
        Path path = root.resolve(relative);
        if (!supported(path)) throw new NoSuchFileException("Unknown video");
        return path;
    }

    private boolean supported(Path path) {
        if (!path.startsWith(root) || path.equals(root) || !path.equals(path.normalize())) return false;
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot < 1 || !TYPES.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT))) return false;
        for (Path p = path; !p.equals(root); p = p.getParent()) {
            if (p.getFileName().toString().startsWith(".") || Files.isSymbolicLink(p)) return false;
        }
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
    }

    private Path directory(Path source) {
        return cache.resolve(root.relativize(source));
    }

    public Path variant(Path source, String version, boolean cover) {
        return directory(source).resolve(version + (cover ? ".webp" : ".mp4"));
    }

    private boolean processed(Path source, String version) throws IOException {
        if (Files.exists(directory(source).resolve(version + ".audio"))) return true;
        if (Files.exists(variant(source, version, false)) && Files.exists(variant(source, version, true))) return true;
        Path failure = directory(source).resolve(version + ".failed");
        // 旧版空标记没有区分语音，重新探测一次。
        return Files.exists(failure) && Files.size(failure) > 0
                && System.currentTimeMillis() - Files.getLastModifiedTime(failure).toMillis()
                < Duration.ofHours(6).toMillis();
    }

    public Info info(Path source) throws IOException {
        String version = ImageVariants.version(source);
        boolean smooth = Files.isRegularFile(variant(source, version, false));
        boolean cover = Files.isRegularFile(variant(source, version, true));
        Path duration = directory(source).resolve(version + ".duration");
        int seconds = Files.exists(duration) ? Integer.parseInt(Files.readString(duration)) : 0;
        if (!smooth || !cover) request(source);
        return new Info(version, cover, smooth, pending.contains(source), seconds);
    }

    public void request(Path source) {
        if (!supported(source) || !pending.add(source)) return;
        try {
            String version = ImageVariants.version(source);
            if (processed(source, version)) {
                pending.remove(source);
                return;
            }
            worker.execute(() -> {
                try {
                    encode(source, version);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (IOException | RuntimeException failure) {
                    log.warn("视频处理失败，保留原画播放：{}", failure.getMessage());
                    try {
                        if (supported(source)) Files.writeString(directory(source).resolve(version + ".failed"), "failed");
                    } catch (IOException ignored) { /* 存储暂时不可用 */ }
                } finally {
                    pending.remove(source);
                }
            });
        } catch (IOException | RejectedExecutionException ignored) {
            pending.remove(source); // 队列饱和时由后续访问再次提交，不阻塞上传。
        }
    }

    private void encode(Path source, String version) throws IOException, InterruptedException {
        if (!current(source, version)) return;
        Path dir = Files.createDirectories(directory(source));
        if (Files.getFileStore(dir).getUsableSpace() < 2L * 1024 * 1024 * 1024)
            throw new IOException("剩余空间不足 2 GiB");
        List<String> input = List.of("-v", "error", "-protocol_whitelist", "file", "-format_whitelist",
                FORMATS, "-threads", "1", "-i", source.toString());
        Path probe = Files.createTempFile(dir, "probe-", ".txt");
        try {
            var command = new ArrayList<>(List.of("ffprobe", "-select_streams", "V:0",
                    "-show_entries", "stream=codec_type:format=duration", "-of", "default=nw=1"));
            command.addAll(input);
            run(command, probe, 30);
            var fields = Files.readAllLines(probe);
            if (!current(source, version)) return;
            Files.deleteIfExists(dir.resolve(version + ".failed"));
            // WebM 和 Ogg 也用于语音。V:0 排除了内嵌唱片封面等静态流。
            if (!fields.contains("codec_type=video")) {
                Files.writeString(dir.resolve(version + ".audio"), "");
                return;
            }
            String value = fields.stream().filter(line -> line.startsWith("duration="))
                    .map(line -> line.substring("duration=".length())).findFirst().orElse("N/A");
            double seconds = "N/A".equals(value) ? 0 : Double.parseDouble(value);
            if (!Double.isFinite(seconds) || seconds < 0 || seconds > 7200) throw new IOException("视频时长超限");
            Files.writeString(probe, Integer.toString((int) Math.ceil(seconds)));
            if (!current(source, version)) return;
            Files.move(probe, dir.resolve(version + ".duration"), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(probe);
        }

        for (boolean cover : List.of(true, false)) {
            Path target = variant(source, version, cover);
            if (Files.exists(target)) continue;
            Path temp = Files.createTempFile(dir, "video-", cover ? ".webp" : ".mp4");
            try {
                var command = new ArrayList<>(List.of("ffmpeg", "-nostdin", "-y", "-filter_threads", "1"));
                command.addAll(input);
                command.addAll(List.of("-map", "0:V:0", "-map_metadata", "-1", "-map_chapters", "-1", "-threads:v", "1"));
                if (cover) {
                    command.addAll(List.of("-frames:v", "1", "-vf",
                            "scale='min(480,iw)':'min(480,ih)':force_original_aspect_ratio=decrease",
                            "-c:v", "libwebp", "-quality", "72"));
                } else {
                    command.addAll(List.of("-map", "0:a:0?", "-vf",
                            "fps=25,scale='trunc(iw*min(1,min(854/max(iw,ih),480/min(iw,ih)))/2)*2':"
                            + "'trunc(ih*min(1,min(854/max(iw,ih),480/min(iw,ih)))/2)*2',setsar=1",
                            "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p",
                            "-crf", "23", "-maxrate", "750k", "-bufsize", "1500k", "-g", "50",
                            "-c:a", "aac", "-b:a", "64k", "-ac", "2", "-movflags", "+faststart"));
                }
                command.add(temp.toString());
                run(command, null, cover ? 45 : 3600);
                if (Files.size(temp) == 0) throw new IOException("视频输出为空");
                if (!current(source, version)) return;
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temp);
            }
        }
    }

    private boolean current(Path source, String version) throws IOException {
        return supported(source) && version.equals(ImageVariants.version(source));
    }

    private static void run(List<String> command, Path output, int timeout) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD);
        if (output == null) builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        else builder.redirectOutput(output.toFile());
        Process process = builder.start();
        try {
            if (!process.waitFor(timeout, TimeUnit.SECONDS) || process.exitValue() != 0)
                throw new IOException(command.get(0) + " 超时或无法解码");
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    public void remove(Path source) throws IOException {
        if (!source.startsWith(root) || source.equals(root) || !source.equals(source.normalize())) return;
        Path dir = directory(source);
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path path : files.filter(Files::isRegularFile).toList()) Files.deleteIfExists(path);
        }
        Files.deleteIfExists(dir);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startHistory() {
        history.start();
    }

    private void backfill() {
        try {
            Thread.sleep(60_000);
            if (!Files.isDirectory(root)) return;
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    return dir.getFileName().toString().startsWith(".")
                            ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (history.isInterrupted()) return FileVisitResult.TERMINATE;
                    if (attrs.isRegularFile() && supported(file) && !processed(file, ImageVariants.version(file))) {
                        try {
                            do { Thread.sleep(5000); } while (!pending.isEmpty());
                            request(file);
                        } catch (InterruptedException stop) {
                            return FileVisitResult.TERMINATE;
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (InterruptedException stop) {
            Thread.currentThread().interrupt();
        } catch (IOException error) {
            log.warn("历史视频扫描中断，后续按需处理", error);
        }
    }

    @PreDestroy
    public void close() {
        history.interrupt();
        worker.shutdownNow();
    }
}
