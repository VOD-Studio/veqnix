package com.lxq.file.controller;

import com.lxq.file.service.ImageVariants;
import com.lxq.file.service.VideoVariants;
import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/video")
public class VideoController {
    private final VideoVariants videos;

    public VideoController(VideoVariants videos) {
        this.videos = videos;
    }

    @GetMapping("/info")
    public ResponseEntity<VideoVariants.Info> info(@RequestParam("path") String path) {
        try {
            var info = videos.info(videos.source(path));
            return ResponseEntity.ok().cacheControl(info.smooth() && info.cover()
                    ? CacheControl.maxAge(Duration.ofMinutes(10)).cachePrivate() : CacheControl.noStore()).body(info);
        } catch (IOException | InvalidPathException ignored) {
            return ResponseEntity.notFound().build();
        }
    }

    // 由 Spring MVC 对文件资源处理 Range，包括拖动、续传和 416。
    @GetMapping("/{kind:cover|smooth}")
    public ResponseEntity<FileSystemResource> file(@PathVariable("kind") String kind,
            @RequestParam("path") String path, @RequestParam("v") String version) {
        try {
            Path source = videos.source(path);
            if (!ImageVariants.version(source).equals(version)) return ResponseEntity.notFound().build();
            boolean cover = "cover".equals(kind);
            Path file = videos.variant(source, version, cover);
            if (!Files.isRegularFile(file)) return ResponseEntity.notFound().build();
            return ResponseEntity.ok().contentType(MediaType.parseMediaType(cover ? "image/webp" : "video/mp4"))
                    .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate())
                    .lastModified(Files.getLastModifiedTime(file).toMillis())
                    .body(new FileSystemResource(file));
        } catch (IOException | InvalidPathException ignored) {
            return ResponseEntity.notFound().build();
        }
    }
}
