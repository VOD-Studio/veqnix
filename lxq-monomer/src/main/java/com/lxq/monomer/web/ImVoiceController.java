package com.lxq.monomer.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.entity.ImMessage;
import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.Clip;
import com.lxq.cloud.module.im.group.service.ImGroupMessageService;
import com.lxq.cloud.module.im.group.vo.ImGroupMessageVO;
import com.lxq.cloud.module.im.attachment.ImGroupBotAttachmentReader;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.monomer.local.GroupBotProviders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** 聊天语音按需转文字。只允许当前登录用户可见的语音消息。 */
@RestController
@RequestMapping("/api/im/messages")
@RequiresLogin
public class ImVoiceController
{
    private static final long MAX_BYTES = 20L * 1024 * 1024;
    private static final List<String> EXTENSIONS = List.of("webm", "mp3", "wav", "m4a", "ogg", "aac");
    private final ImMessageMapper messages;
    private final ImGroupMessageService groupMessages;
    private final ImGroupBotAttachmentReader groupReader;
    private final GroupBotProviders providers;
    private final ObjectMapper json;
    private final Path uploadRoot;

    public ImVoiceController(ImMessageMapper messages, ImGroupMessageService groupMessages,
                             ImGroupBotAttachmentReader groupReader, GroupBotProviders providers,
                             ObjectMapper json, @Value("${file.path}") String uploadRoot)
    {
        this.messages = messages;
        this.groupMessages = groupMessages;
        this.groupReader = groupReader;
        this.providers = providers;
        this.json = json;
        this.uploadRoot = Path.of(uploadRoot).toAbsolutePath().normalize();
    }

    @PostMapping("/{messageId}/transcription")
    public R<Map<String, String>> transcribe(@PathVariable Long messageId,
                                             @RequestParam(required = false) Long groupId)
    {
        Long userId = SecurityUtils.getUserId();
        Clip clip = groupId == null ? directClip(userId, messageId) : groupClip(userId, groupId, messageId);
        if (clip == null) return R.fail("语音消息不存在或当前账号不可访问");
        try
        {
            return R.ok(Map.of("text", providers.transcribe(clip)));
        }
        catch (IllegalArgumentException | IllegalStateException error)
        {
            return R.fail(error.getMessage());
        }
    }

    private Clip directClip(Long userId, Long messageId)
    {
        ImMessage message = messageId == null ? null : messages.selectById(messageId);
        if (message == null || !Objects.equals(message.getMsgType(), 3)
                || (!Objects.equals(message.getSenderId(), userId) && !Objects.equals(message.getReceiverId(), userId))
                || !"0".equals(message.getDelFlag())
                || (Objects.equals(message.getSenderId(), userId) && Boolean.TRUE.equals(message.getSenderHidden()))
                || (Objects.equals(message.getReceiverId(), userId) && Boolean.TRUE.equals(message.getReceiverHidden()))) return null;
        try
        {
            JsonNode data = json.readTree(message.getContent());
            return readClip(data.path("url").asText(""));
        }
        catch (Exception ignored) { return null; }
    }

    private Clip groupClip(Long userId, Long groupId, Long messageId)
    {
        if (userId == null || groupId == null || messageId == null) return null;
        try
        {
            ImGroupMessageVO message = groupMessages.visibleToBot(userId, groupId, messageId);
            return message == null || !Objects.equals(message.getMsgType(), 3) ? null : groupReader.clip(message);
        }
        catch (RuntimeException ignored) { return null; }
    }

    private Clip readClip(String url) throws Exception
    {
        String value = url == null ? "" : url.trim().replaceFirst("^/file/statics/", "/statics/");
        if (!value.startsWith("/statics/") || value.contains("..") || value.contains("\\") || value.contains(":")) return null;
        String ext = value.substring(value.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!EXTENSIONS.contains(ext)) return null;
        Path root = uploadRoot.toRealPath();
        Path file = root.resolve(value.substring("/statics/".length())).normalize().toRealPath();
        if (!file.startsWith(root) || !Files.isRegularFile(file) || Files.size(file) > MAX_BYTES) return null;
        String mime = switch (ext) {
            case "mp3" -> "audio/mpeg";
            case "wav" -> "audio/wav";
            case "m4a" -> "audio/mp4";
            case "ogg" -> "audio/ogg";
            case "aac" -> "audio/aac";
            default -> "audio/webm";
        };
        return new Clip(mime, Files.readAllBytes(file), "voice." + ext);
    }
}
