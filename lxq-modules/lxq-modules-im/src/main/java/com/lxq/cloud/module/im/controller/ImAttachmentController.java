package com.lxq.cloud.module.im.controller;

import com.lxq.cloud.module.im.attachment.ImAttachmentDescriptor;
import com.lxq.cloud.module.im.attachment.ImAttachmentChunks;
import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/im/attachments")
@RequiresLogin
@RequiredArgsConstructor
public class ImAttachmentController
{
    private final ImAttachmentService attachments;
    private final ImAttachmentChunks chunks;

    @PostMapping(value = "/chunks", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<ImAttachmentChunks.Progress> uploadChunk(@RequestParam("key") String key,
            @RequestParam("name") String name, @RequestParam("total") long total, @RequestParam("offset") long offset,
            @RequestParam(value = "file", required = false) MultipartFile file)
    {
        return R.ok(chunks.accept(SecurityUtils.getUserId(), key, name, total, offset, file));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<ImAttachmentDescriptor> upload(@RequestParam("file") MultipartFile file)
    {
        return R.ok(attachments.upload(SecurityUtils.getUserId(), file));
    }

    @GetMapping("/{attachmentId}")
    public ResponseEntity<Resource> download(@PathVariable String attachmentId)
    {
        var file = attachments.download(SecurityUtils.getUserId(), attachmentId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().cachePrivate())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(file.size())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.name(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(file.content());
    }

    @DeleteMapping("/{attachmentId}")
    public R<Void> discard(@PathVariable String attachmentId)
    {
        attachments.discard(SecurityUtils.getUserId(), attachmentId);
        return R.ok();
    }
}
