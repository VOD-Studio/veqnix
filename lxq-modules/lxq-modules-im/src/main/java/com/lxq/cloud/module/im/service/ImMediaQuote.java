package com.lxq.cloud.module.im.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.regex.Pattern;

/** 旧图集的引用只记录可见序号。定位附件时始终使用服务端已授权的原消息。 */
public record ImMediaQuote(String label, int index)
{
    private static final Pattern MEDIA_QUOTE = Pattern.compile("\\[(?:图片|视频) 第 ([1-9]|1[0-2]) [张项]\\]");

    public static ImMediaQuote parse(String label)
    {
        var match = MEDIA_QUOTE.matcher(label);
        return match.matches() ? new ImMediaQuote(label, Integer.parseInt(match.group(1)) - 1) : null;
    }

    public JsonNode select(JsonNode content)
    {
        JsonNode items = content.has("items") ? content.path("items") : content.path("images");
        if (!items.isArray()) return null;
        // 与聊天气泡保持一致，图片/视频配文里的表情不占序号。
        var visible = new ArrayList<JsonNode>();
        for (var item : items) if (!item.path("emoji").asBoolean()) visible.add(item);
        if (visible.isEmpty()) items.forEach(visible::add);
        if (visible.size() < 2 || index >= visible.size()) return null;
        var selected = visible.get(index);
        return isVideo(selected) == label.startsWith("[视频") ? selected : null;
    }

    public static boolean isVideo(JsonNode item)
    {
        return item.path("mimeType").asText().startsWith("video/");
    }
}
