package com.lxq.cloud.module.im.federation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** 本站按文字保存表情，跨站使用对端支持的贴纸和行内图片。只允许读取随应用打包的图。 */
final class ImFederationFaces
{
    private static final Pattern TOKEN = Pattern.compile("\\[[^\\[\\]\\s]{2}·[^\\[\\]\\s]{1,10}]");
    private static final int MAX_ITEMS = 12;
    private static final Map<String, Face> FACES = new HashMap<>();
    private static final Map<String, ImFederationMedia.Download> DOWNLOADS = new HashMap<>();

    private record Face(String id, long size) {}

    static
    {
        try (var stream = new ClassPathResource("im-faces/catalog.json").getInputStream())
        {
            Map<String, String> catalog = new ObjectMapper().readValue(stream, new TypeReference<>() {});
            for (var entry : catalog.entrySet())
            {
                var image = new ClassPathResource("im-faces/" + entry.getValue() + ".webp");
                String uuid = UUID.nameUUIDFromBytes(("lxq-face-v1:" + entry.getKey()).getBytes(StandardCharsets.UTF_8)).toString();
                FACES.put(entry.getKey(), new Face(uuid, image.contentLength()));
                var download = new ImFederationMedia.Download("image/webp", image);
                DOWNLOADS.put("emoji-" + uuid, download);
                DOWNLOADS.put("sticker-" + uuid, download);
            }
        }
        catch (IOException e)
        {
            throw new IllegalStateException("无法加载跨站表情图集", e);
        }
    }

    static ImFederationMedia.Download download(String id)
    {
        return DOWNLOADS.get(id);
    }

    // 同一表情只传一次，重复出现的位置用同一个 :alt: 标记。超出对端上限时保留原文。
    static boolean attach(String body, Map<String, Object> payload, String domain)
    {
        if (!body.contains("·")) return false;
        var matcher = TOKEN.matcher(body);
        Map<String, Map<String, Object>> items = new LinkedHashMap<>();
        StringBuilder caption = new StringBuilder();
        while (matcher.find())
        {
            String token = matcher.group();
            Face face = FACES.get(token);
            if (face == null || (items.size() == MAX_ITEMS && !items.containsKey(token))) continue;
            String alt = token.substring(1, token.length() - 1);
            String prefix = token.equals(body) ? "sticker-" : "emoji-";
            // 编辑事件的内层媒体不会由边车补域名，发送时统一使用完整地址。
            items.putIfAbsent(token, Map.of("media_id", prefix + face.id() + "@" + domain, "mime_type", "image/webp",
                    "size", face.size(), "width", 128, "height", 128, "alt", alt));
            matcher.appendReplacement(caption, ":" + alt + ":");
        }
        if (items.isEmpty()) return false;
        payload.put("items", items.values());
        payload.put("caption", matcher.appendTail(caption).toString());
        return true;
    }
}
