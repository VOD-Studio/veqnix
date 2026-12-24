package com.lxq.monomer.local;

import com.lxq.cloud.module.ai.service.AiAttachmentService;
import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Semaphore;

@RestController
@RequiresLogin
public class ChatFilePreview
{
    private final AiAttachmentService extractor;
    private final ImAttachmentService attachments;
    public ChatFilePreview(AiAttachmentService extractor, ImAttachmentService attachments)
    {
        this.extractor = extractor;
        this.attachments = attachments;
    }

    private static final Semaphore READERS = new Semaphore(2);
    private static final Set<String> TEXT = Set.of(("txt md markdown csv tsv java kt kts js mjs cjs jsx ts tsx vue svelte "
            + "css scss sass less html htm xhtml svg xml py pyw c h cc cpp cxx hpp cs go php rs rb swift lua sh bash "
            + "bat cmd ps1 r dart groovy sql json jsonl json5 yaml yml ini toml conf config cfg properties log gradle "
            + "diff patch gitignore makefile dockerfile readme license").split(" "));
    private static final Set<String> ARCHIVES = Set.of("zip", "epub", "tar", "gz", "tgz", "7z");
    private static final Set<String> OFFICE = Set.of("doc", "docx", "xls", "xlsx", "ppt", "pptx", "pdf");

    @GetMapping("/api/im/attachments/{id}/preview")
    public R<String> preview(@PathVariable("id") String id, jakarta.servlet.http.HttpServletResponse response)
    {
        response.setHeader("Cache-Control", "private, no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        var file = attachments.download(SecurityUtils.getUserId(), id);
        if (file.size() > 50L * 1024 * 1024) return R.fail("文档预览最多支持 50 MB，请下载后查看");
        try
        {
            String text = extract(file, extractor);
            return text.isBlank() ? R.fail("没有可预览的文字，请下载后查看") : R.ok(text);
        }
        catch (IOException | RuntimeException ex) { return R.fail("无法提取内容，文件可能已加密、损坏或超过解析限制"); }
    }

    static String extension(String name)
    {
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    static boolean textFile(String name) { return TEXT.contains(extension(name)); }

    static String extract(ImAttachmentService.Download file, AiAttachmentService extractor) throws IOException
    {
        if (file.size() > 50L * 1024 * 1024) return "";
        if (!READERS.tryAcquire()) throw new ServiceException("正在处理其他文件，请稍后重试");
        try
        {
            String ext = extension(file.name());
            if (textFile(file.name()))
            {
                try (var input = file.content().getInputStream()) { return readText(input); }
            }
            if (ARCHIVES.contains(ext)) return ChatArchiveReader.read(file.content().getFile().toPath(), file.name());
            if (ext.equals("mobi")) return ChatMobiReader.read(file.content().getFile().toPath());
            if (OFFICE.contains(ext)) return extractor.extractFileText(file.content().getFile().toPath(), file.name());
            return "";
        }
        finally { READERS.release(); }
    }

    static String readText(InputStream input) throws IOException
    {
        byte[] bytes = input.readNBytes(96 * 1024);
        boolean utf16 = bytes.length >= 2 && ((bytes[0] == -1 && bytes[1] == -2) || (bytes[0] == -2 && bytes[1] == -1));
        String text = new String(bytes, utf16 ? StandardCharsets.UTF_16 : StandardCharsets.UTF_8);
        if (text.indexOf(0) >= 0) return "";
        if (!utf16 && text.indexOf('\ufffd') >= 0)
        {
            String chinese = new String(bytes, Charset.forName("GB18030"));
            if (chinese.indexOf('\ufffd') < 0) text = chinese;
        }
        return text.length() > 24000 ? text.substring(0, 24000) + "\n…内容已截断" : text;
    }
}
