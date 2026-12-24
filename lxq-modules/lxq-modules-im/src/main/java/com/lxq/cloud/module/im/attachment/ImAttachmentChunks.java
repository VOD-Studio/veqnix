package com.lxq.cloud.module.im.attachment;

import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static java.nio.file.StandardOpenOption.*;

/** 分片只写入私有目录。按账户、消息、文件名和总大小隔离，重试以磁盘上的实际偏移为准。 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ImAttachmentChunks
{
    private final ImAttachmentService attachments;
    public static final int CHUNK_SIZE = 4 * 1024 * 1024;
    public record Progress(long offset, ImAttachmentDescriptor attachment) {}

    public Progress accept(Long user, String key, String name, long total, long offset, MultipartFile part)
    {
        if (user == null || key == null || !key.matches("[a-zA-Z0-9_-]{8,80}") || name == null
                || name.length() > 512 || total < 1 || total > ImAttachmentService.MAX_BYTES
                || offset < -1 || offset > total)
            throw new ServiceException("分片参数无效");
        String identity = user + "/" + key + "/" + total + "/" + name;
        UUID id = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
        try
        {
            Path path = attachments.storageDirectory().resolve(id + ".part");
            if (offset < 0 && !Files.exists(path)) return new Progress(0, null);
            boolean completed = false;
            try (FileChannel channel = FileChannel.open(path, CREATE, WRITE, LinkOption.NOFOLLOW_LINKS);
                 var lock = channel.tryLock(ImAttachmentService.MAX_BYTES + 1, 1, false))
            {
                if (lock == null) throw busy();
                long current = channel.size();
                if (offset != current) return new Progress(current, null);
                if (offset == total)
                {
                    var result = attachments.storeCompleted(user, name, path);
                    completed = true;
                    return new Progress(total, result);
                }
                if (part == null || part.getSize() != Math.min(CHUNK_SIZE, total - offset))
                    throw new ServiceException("分片大小不正确");
                try (var input = part.getInputStream())
                {
                    byte[] data = input.readNBytes(CHUNK_SIZE + 1);
                    if (data.length != part.getSize()) throw new ServiceException("分片不完整");
                    channel.position(offset);
                    var buffer = ByteBuffer.wrap(data);
                    while (buffer.hasRemaining()) channel.write(buffer);
                    channel.force(false);
                }
                return new Progress(channel.size(), null);
            }
            finally
            {
                if (completed) ImAttachmentService.deleteFile(path);
            }
        }
        catch (OverlappingFileLockException ex) { throw busy(); }
        catch (IOException ex) { throw new ServiceException("分片写入失败，请重试"); }
    }

    private ServiceException busy() { return new ServiceException("附件正在上传，请稍后重试"); }

    @Scheduled(initialDelay = 600000, fixedDelay = 3600000)
    public void expire()
    {
        Instant cutoff = Instant.now().minus(Duration.ofDays(2));
        try (var paths = Files.newDirectoryStream(attachments.storageDirectory(), "*.part"))
        {
            for (Path path : paths)
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                        && Files.getLastModifiedTime(path).toInstant().isBefore(cutoff))
                    ImAttachmentService.deleteFile(path);
        }
        catch (IOException ex) { log.warn("清理过期附件分片失败", ex); }
    }
}
