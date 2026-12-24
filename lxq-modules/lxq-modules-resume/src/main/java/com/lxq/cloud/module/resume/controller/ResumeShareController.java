package com.lxq.cloud.module.resume.controller;

import com.lxq.cloud.module.resume.entity.ResumeFile;
import com.lxq.cloud.module.resume.service.ResumeShareService;
import com.lxq.common.core.exception.ServiceException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * 个人简历公开分享只读端点（白名单放行 /resume/api/share/**，密码校验在服务层闭环）
 */
@RestController
@RequestMapping("/api/share")
@RequiredArgsConstructor
@Tag(name = "简历公开分享")
public class ResumeShareController {

    private final ResumeShareService resumeShareService;

    @Value("${hr.upload.dir:./data/uploads}")
    private String uploadDir;

    @GetMapping("/{token}")
    @Operation(summary = "访问公开分享的简历（如设密码则先返回脱敏摘要）")
    public Map<String, Object> inspect(@PathVariable("token") String token) {
        return resumeShareService.inspectPublicShare(token);
    }

    @PostMapping("/{token}/unlock")
    @Operation(summary = "输入密码解锁公开分享的简历")
    public Map<String, Object> unlock(@PathVariable("token") String token,
                                      @RequestBody(required = false) Map<String, String> body) {
        String password = body == null ? null : body.get("password");
        return resumeShareService.unlockPublicShare(token, password);
    }

    @GetMapping("/{token}/attachment")
    @Operation(summary = "查看或下载公开分享简历的原始附件")
    public ResponseEntity<Resource> attachment(@PathVariable("token") String token,
                                               @RequestHeader(name = "X-Resume-Unlock", required = false) String headerUnlock,
                                               @RequestParam(name = "unlock", required = false) String queryUnlock) {
        String unlockToken = headerUnlock != null && !headerUnlock.isBlank() ? headerUnlock : queryUnlock;
        ResumeFile file = resumeShareService.resolveSharedAttachment(token, unlockToken);
        Path uploadRoot = Path.of(uploadDir).toAbsolutePath().normalize();
        Path path = Path.of(file.getFilePath()).toAbsolutePath().normalize();
        if (!path.startsWith(uploadRoot)) {
            throw new ServiceException("简历附件路径不合法");
        }
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("附件文件不存在或已被清理");
        }
        String type = switch (file.getFileType() == null ? "" : file.getFileType().toLowerCase()) {
            case "pdf" -> "application/pdf";
            case "doc" -> "application/msword";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            default -> "application/octet-stream";
        };
        String encoded = URLEncoder.encode(file.getFileName(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(type))
                .header("Content-Disposition", "inline; filename*=UTF-8''" + encoded)
                .body(new FileSystemResource(path));
    }
}
