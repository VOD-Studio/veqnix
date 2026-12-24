package com.lxq.cloud.module.im.attachment;

import com.lxq.cloud.module.im.entity.ImMessage;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.mapper.ImAttachmentMapper;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.common.core.exception.ServiceException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@Slf4j
public class ImAttachmentService
{
    public static final int MESSAGE_TYPE = 9;
    public static final long MAX_BYTES = 500L * 1024 * 1024;
    private static final int MAX_NAME_LENGTH = 160;
    private static final Pattern ATTACHMENT_ID = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern UNSAFE_FILENAME_CHARACTERS = Pattern.compile("[\\p{Cc}\\p{Cf}<>:\"|?*]");

    private final ImAttachmentMapper attachmentMapper;
    private final ImMessageMapper messageMapper;
    private final ImGroupMessageMapper groupMessageMapper;
    private final ImGroupService groupService;
    private final Path publicFileRoot;
    private final Path root;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ImAttachmentScanner scanner;

    public ImAttachmentService(ImAttachmentMapper attachmentMapper, ImMessageMapper messageMapper,
                               ImGroupMessageMapper groupMessageMapper, ImGroupService groupService,
                               @Value("${file.path}") String publicFilePath,
                               @Value("${im.attachments.path:}") String attachmentPath)
    {
        this.attachmentMapper = attachmentMapper;
        this.messageMapper = messageMapper;
        this.groupMessageMapper = groupMessageMapper;
        this.groupService = groupService;
        this.publicFileRoot = Path.of(publicFilePath).toAbsolutePath().normalize();
        this.root = attachmentPath.isBlank()
                ? publicFileRoot.resolveSibling("im-attachments") : Path.of(attachmentPath).toAbsolutePath().normalize();
        requirePrivateRoot(root, publicFileRoot);
    }

    public ImAttachmentDescriptor upload(Long userId, MultipartFile file)
    {
        if (file == null || file.isEmpty())
        {
            throw new ServiceException("请选择要发送的文件");
        }
        if (file.getSize() > MAX_BYTES)
        {
            throw tooLarge();
        }

        return store(userId, file.getOriginalFilename(), path -> copyToTemporaryFile(file, path), null, -1);
    }

    ImAttachmentDescriptor storeCompleted(Long user, String name, Path path)
    {
        return store(user, name, target -> {
            Files.copy(path, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return Files.size(target);
        }, null, -1);
    }

    @FunctionalInterface
    public interface Source { long copyTo(Path target) throws IOException; }

    /** 对端文件同样经过本地格式验证、大小限制和私有目录存储，不使用远端附件主键。 */
    public ImAttachmentDescriptor importGroupFile(long owner, String originalName, String mime, long size, Source input)
    {
        if (size < 1 || size > MAX_BYTES || mime == null) throw unavailable();
        return store(owner, originalName, input, mime, size);
    }

    private ImAttachmentDescriptor store(Long userId, String originalName, Source source, String expectedMime, long expectedSize)
    {
        String name = fileName(originalName);
        ImAttachmentFormat format = ImAttachmentFormat.fromName(name);
        String id = UUID.randomUUID().toString();
        Path temp = null;
        Path moved = null;
        boolean persisted = false;
        try
        {
            Path directory = storageDirectory();
            temp = Files.createTempFile(directory, "upload-", ".tmp");
            long size = source.copyTo(temp);
            if (size <= 0 || size > MAX_BYTES || size != Files.size(temp)) throw unavailable();
            if (expectedSize >= 0 && (size != expectedSize || !format.mediaType().equals(expectedMime)))
                throw unavailable();
            try
            {
                format.verify(temp);
                if (scanner != null) scanner.scan(temp);
            }
            catch (IOException e)
            {
                throw new ServiceException("无法校验文件格式，请确认文件完整");
            }

            Path destination = directory.resolve(id);
            moved = Files.move(temp, destination);
            ImAttachment attachment = new ImAttachment();
            attachment.setId(id);
            attachment.setOwnerId(userId);
            attachment.setFileName(name);
            attachment.setSizeBytes(size);
            attachment.setMediaType(format.mediaType());
            attachment.setCreatedAt(LocalDateTime.now());
            if (attachmentMapper.insert(attachment) != 1)
            {
                throw new ServiceException("文件保存失败，请重试");
            }
            if (expectedSize >= 0 && TransactionSynchronizationManager.isSynchronizationActive())
            {
                TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization()
                        {
                            @Override public void afterCompletion(int status)
                            {
                                if (status == STATUS_ROLLED_BACK) deleteFile(destination);
                            }
                        });
            }
            persisted = true;
            return attachment.descriptor();
        }
        catch (IOException e)
        {
            log.warn("无法写入 IM 附件 {}", id, e);
            throw new ServiceException("文件保存失败，请重试");
        }
        finally
        {
            deleteFile(temp);
            if (!persisted)
            {
                deleteFile(moved);
            }
        }
    }

    public ImAttachmentDescriptor requireOwned(Long userId, String attachmentId)
    {
        ImAttachment attachment = find(attachmentId);
        if (userId == null || !Objects.equals(attachment.getOwnerId(), userId))
        {
            throw unavailable();
        }
        return attachment.descriptor();
    }

    /** 由消息发送事务调用，确保文件只属于成功持久化的一条消息。 */
    public void bind(Long userId, String attachmentId, Long messageId, boolean group)
    {
        if (attachmentMapper.bind(attachmentId, userId, group ? null : messageId, group ? messageId : null) != 1)
        {
            throw new ServiceException("文件已发送或已失效，请重新上传");
        }
    }

    public Download download(Long userId, String attachmentId)
    {
        ImAttachment attachment = find(attachmentId);
        if (userId == null || (attachment.getDirectMessageId() == null
                ? !groupMessageVisible(attachment.getGroupMessageId(), userId, null)
                : !directMessageVisible(attachment.getDirectMessageId(), userId)))
        {
            throw unavailable();
        }
        return download(attachment);
    }

    /** 机器人只能读取当前群的指定消息，不能用提问者在私聊或其他群的下载权限。 */
    public Download downloadGroupAttachment(Long userId, Long groupId, Long messageId, String attachmentId)
    {
        ImAttachment attachment = find(attachmentId);
        if (userId == null || groupId == null || messageId == null || attachment.getDirectMessageId() != null
                || !messageId.equals(attachment.getGroupMessageId()) || !groupMessageVisible(messageId, userId, groupId))
        {
            throw unavailable();
        }
        return download(attachment);
    }

    /** 仅供内网边车按已发布的随机媒体 ID 回源，不依赖上传人此时是否还在群内。 */
    public Download publishedGroupFile(long messageId, long owner, String attachmentId)
    {
        ImAttachment file = find(attachmentId);
        if (!Objects.equals(file.getOwnerId(), owner) || !Objects.equals(file.getGroupMessageId(), messageId)
                || file.getDirectMessageId() != null) throw unavailable();
        return download(file);
    }

    private Download download(ImAttachment attachment)
    {
        try
        {
            Path path = storageDirectory().resolve(attachment.getId());
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) != attachment.getSizeBytes())
            {
                throw unavailable();
            }
            return new Download(attachment.getFileName(), attachment.getSizeBytes(), new FileSystemResource(path),
                    attachment.getMediaType());
        }
        catch (IOException e)
        {
            throw unavailable();
        }
    }

    public void discard(Long userId, String attachmentId)
    {
        if (isAttachmentId(attachmentId) && attachmentMapper.deleteUnbound(attachmentId, userId) == 1)
        {
            deleteStoredFile(attachmentId);
        }
    }

    /** 文件持久化成功而消息未发出时，给前端保留两天重试时间。 */
    @Scheduled(initialDelay = 600_000, fixedDelay = 600_000)
    public void expireUnsent()
    {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(2);
        for (String id : attachmentMapper.findExpired(cutoff))
        {
            if (isAttachmentId(id) && attachmentMapper.deleteExpired(id, cutoff) == 1)
            {
                deleteStoredFile(id);
            }
        }
    }

    private ImAttachment find(String id)
    {
        if (!isAttachmentId(id))
        {
            throw unavailable();
        }
        ImAttachment attachment = attachmentMapper.selectById(id);
        if (attachment == null)
        {
            throw unavailable();
        }
        return attachment;
    }

    private boolean directMessageVisible(Long messageId, Long userId)
    {
        ImMessage message = messageMapper.selectById(messageId);
        if (message == null || !"0".equals(message.getDelFlag()) || !Objects.equals(message.getMsgType(), MESSAGE_TYPE))
        {
            return false;
        }
        return (Objects.equals(message.getReceiverId(), userId) && !Boolean.TRUE.equals(message.getReceiverHidden()))
                || (Objects.equals(message.getSenderId(), userId) && !Boolean.TRUE.equals(message.getSenderHidden()));
    }

    private boolean groupMessageVisible(Long messageId, Long userId, Long expectedGroupId)
    {
        if (messageId == null)
        {
            return false;
        }
        ImGroupMessage message = groupMessageMapper.selectById(messageId);
        if (message == null || !"0".equals(message.getDelFlag()) || !Objects.equals(message.getMsgType(), MESSAGE_TYPE)
                || (expectedGroupId != null && !expectedGroupId.equals(message.getGroupId()))
                || (Objects.equals(message.getSenderId(), userId) && Boolean.TRUE.equals(message.getSenderHidden())))
        {
            return false;
        }
        try
        {
            var member = groupService.requireActiveMember(message.getGroupId(), userId);
            return message.getId() > member.getJoinMessageId() && !groupMessageMapper.isHiddenFromMember(messageId, userId);
        }
        catch (ServiceException e)
        {
            return false;
        }
    }

    Path storageDirectory() throws IOException
    {
        Files.createDirectories(root);
        Path actualRoot = root.toRealPath();
        Path actualPublicRoot = Files.exists(publicFileRoot) ? publicFileRoot.toRealPath() : publicFileRoot;
        requirePrivateRoot(actualRoot, actualPublicRoot);
        return actualRoot;
    }

    private static void requirePrivateRoot(Path privateRoot, Path publicRoot)
    {
        if (privateRoot.startsWith(publicRoot) || publicRoot.startsWith(privateRoot))
        {
            throw new IllegalStateException("IM 附件存储必须与公开上传目录分离");
        }
    }

    private static long copyToTemporaryFile(MultipartFile file, Path path) throws IOException
    {
        long size = 0;
        try (var input = file.getInputStream(); var output = Files.newOutputStream(path))
        {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1)
            {
                size += count;
                if (size > MAX_BYTES)
                {
                    throw tooLarge();
                }
                output.write(buffer, 0, count);
            }
        }
        if (size == 0)
        {
            throw new ServiceException("请选择要发送的文件");
        }
        return size;
    }

    static String fileName(String original)
    {
        if (original == null)
        {
            throw new ServiceException("文件名不能为空");
        }
        int start = Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1;
        String name = UNSAFE_FILENAME_CHARACTERS.matcher(original.substring(start)).replaceAll("_").strip().replaceFirst("[. ]+$", "");
        if (name.isBlank()) throw new ServiceException("文件名不能为空");
        int extension = name.lastIndexOf('.');
        if (extension <= 0 || name.length() - extension > 64) extension = name.length();
        String stem = name.substring(0, extension);
        String suffix = name.substring(extension);
        int stemLength = Math.min(stem.codePointCount(0, stem.length()), MAX_NAME_LENGTH - suffix.length());
        return stem.substring(0, stem.offsetByCodePoints(0, stemLength)) + suffix;
    }

    private static boolean isAttachmentId(String id)
    {
        return id != null && id.length() == 36 && ATTACHMENT_ID.matcher(id).matches();
    }

    private void deleteStoredFile(String id)
    {
        try
        {
            deleteFile(storageDirectory().resolve(id));
        }
        catch (IOException e)
        {
            log.warn("无法清理 IM 附件 {}", id, e);
        }
    }

    static void deleteFile(Path path)
    {
        if (path != null)
        {
            try
            {
                Files.deleteIfExists(path);
            }
            catch (IOException e)
            {
                log.warn("无法清理 IM 附件文件 {}", path.getFileName(), e);
            }
        }
    }

    private static ServiceException unavailable()
    {
        return new ServiceException("文件不存在或无权下载");
    }

    private static ServiceException tooLarge()
    {
        return new ServiceException("单个文件不能超过 500 MB");
    }

    public record Download(String name, long size, Resource content, String mediaType)
    {
    }
}
