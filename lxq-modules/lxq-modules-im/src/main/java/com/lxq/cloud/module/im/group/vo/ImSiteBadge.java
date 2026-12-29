package com.lxq.cloud.module.im.group.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 来源站点自定义用户身份徽标（如站长、超管、论坛管理员等，不硬编码固定枚举）。
 *
 * <p>与 Kizuna 0.4.0 协议及各联邦站点保持一致：最多 4 枚、单标签不超过 24 个 Unicode 字符、
 * tone 仅接受 accent / neutral（其余归为空串）、按标签忽略大小写去重。</p>
 */
public record ImSiteBadge(String label, @JsonInclude(JsonInclude.Include.NON_EMPTY) String tone)
{
    public static final int MAX_COUNT = 4;
    public static final int MAX_LABEL_CODE_POINTS = 24;

    public static List<ImSiteBadge> normalize(List<ImSiteBadge> raw)
    {
        if (raw == null || raw.isEmpty()) return List.of();
        List<ImSiteBadge> result = new ArrayList<>(Math.min(raw.size(), MAX_COUNT));
        Set<String> seen = new LinkedHashSet<>();
        for (ImSiteBadge item : raw)
        {
            if (item == null || item.label() == null) continue;
            String label = trimToCodePoints(item.label().strip(), MAX_LABEL_CODE_POINTS);
            if (label.isEmpty()) continue;
            String key = label.toLowerCase(Locale.ROOT);
            if (!seen.add(key)) continue;
            String tone = normalizeTone(item.tone());
            result.add(new ImSiteBadge(label, tone));
            if (result.size() >= MAX_COUNT) break;
        }
        return List.copyOf(result);
    }

    public static List<ImSiteBadge> fromJsonNode(JsonNode node)
    {
        if (node == null || !node.isArray() || node.isEmpty()) return List.of();
        List<ImSiteBadge> parsed = new ArrayList<>();
        for (JsonNode entry : node)
        {
            if (entry == null || !entry.isObject()) continue;
            String label = entry.path("label").asText("");
            String tone = entry.path("tone").asText("");
            parsed.add(new ImSiteBadge(label, tone));
        }
        return normalize(parsed);
    }

    public static List<ImSiteBadge> fromJson(ObjectMapper mapper, String raw)
    {
        if (raw == null || raw.isBlank()) return List.of();
        try
        {
            return fromJsonNode(mapper.readTree(raw));
        }
        catch (JsonProcessingException ignored)
        {
            return List.of();
        }
    }

    public static String toJson(ObjectMapper mapper, List<ImSiteBadge> badges)
    {
        List<ImSiteBadge> clean = normalize(badges);
        if (clean.isEmpty()) return null;
        try
        {
            return mapper.writeValueAsString(clean);
        }
        catch (JsonProcessingException e)
        {
            throw new IllegalStateException("站点身份徽标序列化失败", e);
        }
    }

    public static List<Map<String, String>> toAdapterList(List<ImSiteBadge> badges)
    {
        List<ImSiteBadge> clean = normalize(badges);
        if (clean.isEmpty()) return List.of();
        List<Map<String, String>> list = new ArrayList<>(clean.size());
        for (ImSiteBadge badge : clean)
        {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("label", badge.label());
            if (!badge.tone().isEmpty()) item.put("tone", badge.tone());
            list.add(item);
        }
        return list;
    }

    private static String normalizeTone(String raw)
    {
        if (raw == null) return "";
        String lower = raw.strip().toLowerCase(Locale.ROOT);
        return ("accent".equals(lower) || "neutral".equals(lower)) ? lower : "";
    }

    private static String trimToCodePoints(String value, int maxCodePoints)
    {
        if (value.codePointCount(0, value.length()) <= maxCodePoints) return value;
        int endIndex = value.offsetByCodePoints(0, maxCodePoints);
        return value.substring(0, endIndex).strip();
    }
}
