package com.lxq.file.controller;

import com.lxq.file.service.ImageMaintenance;
import com.lxq.file.service.ImageVariants;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 与公开静态资源共用文件根目录。旧客户端的 w 只映射到固定三档，绝不回送原文件。 */
@RestController
public class ThumbController
{
    private final ImageVariants variants;
    private final ImageMaintenance maintenance;

    public ThumbController(ImageVariants variants, ImageMaintenance maintenance)
    {
        this.variants = variants;
        this.maintenance = maintenance;
    }

    @GetMapping("/thumb/**")
    public ResponseEntity<Resource> thumb(HttpServletRequest request,
            @RequestParam(name = "size", required = false) String size,
            @RequestParam(name = "w", defaultValue = "480") int width)
    {
        String tier = size == null ? (width <= 128 ? "s" : width <= 640 ? "m" : "l") : size;
        if (!ImageVariants.validSize(tier)) return ResponseEntity.badRequest().build();
        try
        {
            // getPath 只解码一次，保留文件名中的加号。
            String path = new URI(request.getRequestURI()).getPath();
            int at = path.indexOf("/thumb/");
            String relative = at < 0 ? "" : path.substring(at + "/thumb/".length());
            if (relative.isBlank() || relative.startsWith("/") || relative.contains("\\")
                    || relative.contains(":") || relative.indexOf(0) >= 0)
            {
                return ResponseEntity.badRequest().build();
            }
            Path source = variants.root().resolve(relative);
            var result = variants.render(source, tier, false, () -> maintenance.requested(source));
            var file = new FileSystemResource(result.file());
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("image/webp"))
                    .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePublic())
                    .eTag("\"v2-" + tier + "-" + result.version() + "-" + file.lastModified() + "\"")
                    .body(file);
        }
        catch (URISyntaxException | InvalidPathException ex)
        {
            return ResponseEntity.badRequest().build();
        }
        catch (NoSuchFileException ex)
        {
            return ResponseEntity.notFound().build();
        }
        catch (IOException ex)
        {
            return ResponseEntity.unprocessableEntity().cacheControl(CacheControl.noStore()).build();
        }
    }
}
