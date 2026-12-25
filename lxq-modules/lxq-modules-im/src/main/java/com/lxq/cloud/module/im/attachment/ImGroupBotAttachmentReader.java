package com.lxq.cloud.module.im.attachment;

import com.fasterxml.jackson.databind.JsonNode;
import com.lxq.cloud.module.im.federation.ImBotFederatedMediaReader;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.BotAttachments;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.BotImage;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.service.ImMediaQuote;
import com.lxq.cloud.module.im.vo.ImMessageVO;
import com.lxq.common.core.exception.ServiceException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.Clip;

import static com.lxq.cloud.module.im.service.ImMessageContentValidator.*;

/** 上游负责按消息 ID 和当前成员权限定位，选图不依赖提问措辞。 */
@Component
@Slf4j
public class ImGroupBotAttachmentReader
{
    private static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;
    private static final long MAX_GALLERY_BYTES = 20L * 1024 * 1024;
    private final ImAttachmentService storage;
    private final ObjectMapper json;
    private final Path publicRoot;
    private final ImBotFederatedMediaReader federatedMedia;

    public ImGroupBotAttachmentReader(ImAttachmentService storage, ObjectMapper json, @Value("${file.path}") String root,
                                      ImBotFederatedMediaReader federatedMedia)
    {
        this.federatedMedia = federatedMedia;
        this.storage = storage;
        this.json = json;
        this.publicRoot = Path.of(root).toAbsolutePath().normalize();
    }

    /** 引用具体一项时只读取该项。失效时不回退到封面或整组。 */
    public ImGroupMessageVO quotedItem(ImGroupMessageVO source, ImMediaQuote quote)
    {
        try
        {
            JsonNode selected = quote.select(json.readTree(source.getContent()));
            if (selected == null) return null;
            var item = new ImGroupMessageVO();
            item.setGroupId(source.getGroupId());
            item.setMsgId(source.getMsgId());
            item.setFederationStatus(source.getFederationStatus());
            item.setMsgType(ImMediaQuote.isVideo(selected) ? VIDEO_MESSAGE_TYPE : IMAGE_MESSAGE_TYPE);
            item.setContent(selected.toString());
            return item;
        }
        catch (IOException | RuntimeException ex) { return null; }
    }

    public BotAttachments read(Long viewer, ImGroupMessageVO source)
    {
        try
        {
            if (Objects.equals(source.getMsgType(), IMAGE_MESSAGE_TYPE)) return images(json.readTree(source.getContent()));
            if (Objects.equals(source.getMsgType(), FILE_MESSAGE_TYPE))
            {
                String id = json.readTree(source.getContent()).path("attachmentId").asText("");
                var file = storage.downloadGroupAttachment(viewer, source.getGroupId(), source.getMsgId(), id);
                if (!file.mediaType().startsWith("image/")) return new BotAttachments(List.of(), file, "");
                if (file.size() > MAX_IMAGE_BYTES) return BotAttachments.unavailable("图片超过 10 MB，无法识别");
                var image = new BotImage(file.mediaType(), file.content().getContentAsByteArray(), file.name());
                return new BotAttachments(List.of(image), null, "");
            }
            return BotAttachments.NONE;
        }
        catch (IOException | RuntimeException ex)
        {
            log.debug("群机器人附件不可用 groupId={} msgId={} cause={}", source.getGroupId(), source.getMsgId(),
                    ex.getClass().getSimpleName());
            return BotAttachments.unavailable("附件已不可用或无法读取");
        }
    }

    public Clip clip(ImGroupMessageVO source)
    {
        boolean video = Objects.equals(source.getMsgType(), VIDEO_MESSAGE_TYPE);
        if (!video && !Objects.equals(source.getMsgType(), VOICE_MESSAGE_TYPE)) return null;
        try
        {
            String url = json.readTree(source.getContent()).path("url").asText();
            if (url.startsWith(video ? "/file/statics/kizuna-video/" : "/file/statics/kizuna-audio/"))
                return "confirmed".equals(source.getFederationStatus()) ? federatedMedia.read(url) : null;
            return readLocalClip(url, video);
        }
        catch (IOException | RuntimeException ex) { return null; }
    }

    public BotAttachments readDirect(Long viewer, ImMessageVO source)
    {
        if (source == null) return BotAttachments.NONE;
        try
        {
            if (Objects.equals(source.getMsgType(), IMAGE_MESSAGE_TYPE)) return images(json.readTree(source.getContent()));
            if (Objects.equals(source.getMsgType(), FILE_MESSAGE_TYPE))
            {
                String id = json.readTree(source.getContent()).path("attachmentId").asText("");
                var file = storage.download(viewer, id);
                if (!file.mediaType().startsWith("image/")) return new BotAttachments(List.of(), file, "");
                if (file.size() > MAX_IMAGE_BYTES) return BotAttachments.unavailable("图片超过 10 MB，无法识别");
                var image = new BotImage(file.mediaType(), file.content().getContentAsByteArray(), file.name());
                return new BotAttachments(List.of(image), null, "");
            }
            return BotAttachments.NONE;
        }
        catch (IOException | RuntimeException ex)
        {
            log.debug("私聊机器人附件不可用 msgId={} cause={}", source.getMsgId(), ex.getClass().getSimpleName());
            return BotAttachments.unavailable("附件已不可用或无法读取");
        }
    }

    public Clip clipDirect(ImMessageVO source)
    {
        if (source == null) return null;
        boolean video = Objects.equals(source.getMsgType(), VIDEO_MESSAGE_TYPE);
        if (!video && !Objects.equals(source.getMsgType(), VOICE_MESSAGE_TYPE)) return null;
        try
        {
            String url = json.readTree(source.getContent()).path("url").asText();
            return readLocalClip(url, video);
        }
        catch (IOException | RuntimeException ex) { return null; }
    }

    private Clip readLocalClip(String url, boolean video) throws IOException
    {
        Path path = publicFile(url);
        if (path == null || Files.size(path) > (video ? 50L : 20L) * 1024 * 1024) return null;
        String ext = url.substring(url.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
        if (!(video ? List.of("mp4","mov","webm","mkv") : List.of("webm","mp3","wav","m4a","ogg","aac")).contains(ext)) return null;
        return new Clip((video ? "video/" : "audio/") + ext, Files.readAllBytes(path), "media." + ext);
    }

    private Path publicFile(String url) throws IOException
    {
        url = url.replaceFirst("^/file/statics/", "/statics/");
        if (!url.startsWith("/statics/") || url.contains("..") || url.contains("\\") || url.contains(":")) return null;
        Path root = publicRoot.toRealPath();
        Path path = root.resolve(url.substring("/statics/".length())).normalize().toRealPath();
        return path.startsWith(root) && Files.isRegularFile(path) ? path : null;
    }

    public BotAttachments publicImages(List<String> urls) throws IOException
    {
        return images(json.valueToTree(java.util.Map.of("images", urls.stream()
                .map(url -> java.util.Map.of("url", url)).toList())));
    }

    private BotAttachments images(JsonNode content) throws IOException
    {
        JsonNode gallery = content.path("images");
        int count = gallery.isArray() ? gallery.size() : 1;
        List<BotImage> images = new ArrayList<>();
        long remaining = MAX_GALLERY_BYTES;
        for (int i = 0; i < Math.min(count, MAX_IMAGE_BATCH_SIZE); i++)
        {
            JsonNode item = gallery.isArray() ? gallery.get(i) : content;
            try
            {
                Path path = publicFile(item.path("url").asText(""));
                if (path == null) continue;
                long size = Files.size(path);
                if (size <= 0 || size > MAX_IMAGE_BYTES || size > remaining) continue;
                ImAttachmentFormat format = ImAttachmentFormat.fromName(path.getFileName().toString());
                if (!format.mediaType().startsWith("image/")) continue;
                format.verify(path);
                images.add(new BotImage(format.mediaType(), Files.readAllBytes(path), "群图片" + (i + 1)));
                remaining -= size;
            }
            catch (IOException | IllegalArgumentException | ServiceException ignored)
            {
                // 相册中单张损坏、被删除或格式不支持，仍发送其余可用图片。
            }
        }
        if (images.isEmpty()) return BotAttachments.unavailable("图片不可用、格式不支持或超过 10 MB");
        String notice = images.size() == count ? "" : "共 " + count + " 张图片，仅成功读取 " + images.size() + " 张";
        return new BotAttachments(images, null, notice);
    }
}
