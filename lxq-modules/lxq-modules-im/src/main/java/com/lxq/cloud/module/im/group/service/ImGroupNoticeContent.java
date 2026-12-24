package com.lxq.cloud.module.im.group.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 群聊动态系统消息（msg_type=12）的结构化内容构造器。
 *
 * <p>落库为紧凑 JSON，保留操作人与目标成员的用户 ID 和昵称快照，
 * 展示端可按当前查看者的好友备注与“你”视角动态渲染。</p>
 */
public final class ImGroupNoticeContent
{
    public static final String ACTION_CREATED = "created";
    public static final String ACTION_MEMBER_JOINED = "member_joined";
    public static final String ACTION_MEMBER_LEFT = "member_left";
    public static final String ACTION_MEMBER_REMOVED = "member_removed";
    public static final String ACTION_MEMBER_MUTED = "member_muted";
    public static final String ACTION_MEMBER_UNMUTED = "member_unmuted";
    public static final String ACTION_ADMIN_GRANTED = "admin_granted";
    public static final String ACTION_ADMIN_REVOKED = "admin_revoked";
    public static final String ACTION_ANNOUNCEMENT_UPDATED = "announcement_updated";
    public static final String ACTION_MEMBER_NICKNAME_UPDATED = "member_nickname_updated";
    public static final String ACTION_RENAMED = "renamed";
    public static final String ACTION_AVATAR_UPDATED = "avatar_updated";
    public static final String ACTION_OWNER_TRANSFERRED = "owner_transferred";
    public static final String ACTION_FEDERATION_ENABLED = "federation_enabled";
    public static final String ACTION_FEDERATION_DISABLED = "federation_disabled";
    public static final String ACTION_BOT_UPDATED = "bot_updated";

    private static final int NAME_MAX = 60;
    private static final int DETAIL_MAX = 180;

    private ImGroupNoticeContent()
    {
    }

    public static String encode(ObjectMapper mapper, String action, Long actorId, String actorName,
                                Long targetId, String targetName, String detail)
    {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", action);
        if (actorId != null && actorId > 0)
        {
            payload.put("actorId", actorId);
        }
        String cleanActor = shorten(actorName, NAME_MAX);
        if (!cleanActor.isEmpty())
        {
            payload.put("actorName", cleanActor);
        }
        if (targetId != null && targetId > 0)
        {
            payload.put("targetId", targetId);
        }
        String cleanTarget = shorten(targetName, NAME_MAX);
        if (!cleanTarget.isEmpty())
        {
            payload.put("targetName", cleanTarget);
        }
        String cleanDetail = shorten(detail, DETAIL_MAX);
        if (!cleanDetail.isEmpty())
        {
            payload.put("detail", cleanDetail);
        }
        try
        {
            return mapper.writeValueAsString(payload);
        }
        catch (JsonProcessingException exception)
        {
            throw new IllegalStateException("群动态系统消息序列化失败", exception);
        }
    }

    private static String shorten(String value, int max)
    {
        if (value == null)
        {
            return "";
        }
        String cleaned = value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').strip();
        if (cleaned.length() <= max)
        {
            return cleaned;
        }
        return cleaned.substring(0, max);
    }
}
