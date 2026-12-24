package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import static com.lxq.cloud.module.im.service.ImMessageContentValidator.*;

/** Only a bounded, display-safe snippet. Never forward structured payloads or quoted history. */
public record ImNotificationPreview(String title, String text)
{
    private static final ObjectMapper JSON = new ObjectMapper();

    public static void add(Map<String, ImNotificationPreview> out, String key, String sender,
                           String group, Integer type, String content)
    {
        if (type == null || type == REVOKED_MESSAGE_TYPE || type == GROUP_NOTICE_MESSAGE_TYPE) return;
        String name = clean(sender, 36);
        String room = clean(group, 36);
        if (name.isEmpty()) return;
        String text = switch (type) {
            case TEXT_MESSAGE_TYPE -> clean(content, 120);
            case QUOTED_MESSAGE_TYPE -> reply(content);
            case IMAGE_MESSAGE_TYPE -> "[图片]";
            case VOICE_MESSAGE_TYPE -> "[语音]";
            case VIDEO_MESSAGE_TYPE -> "[视频]";
            case FILE_MESSAGE_TYPE -> "[文件]";
            case VOTE_MESSAGE_TYPE -> "[投票]";
            case TASK_MESSAGE_TYPE -> "[任务]";
            case GAME_INVITE_MESSAGE_TYPE -> "[游戏邀请]";
            case PAT_MESSAGE_TYPE -> "[拍一拍]";
            default -> "[新消息]";
        };
        if (!text.isEmpty()) out.put(key, new ImNotificationPreview(
                room.isEmpty() ? name : name + " · " + room, text));
    }

    private static String reply(String content)
    {
        try {
            var text = JSON.readTree(content).path("text");
            if (text.isTextual()) return clean(text.textValue(), 120);
        } catch (java.io.IOException | RuntimeException ignored) { }
        return "[回复]";
    }

    private static String clean(String value, int length)
    {
        if (value == null) return "";
        String line = value.replaceAll("[\\p{Cc}\\p{Z}\\u202a-\\u202e\\u2066-\\u2069]+", " ").strip();
        return line.codePointCount(0, line.length()) <= length ? line :
                line.substring(0, line.offsetByCodePoints(0, length - 1)) + "…";
    }
}
