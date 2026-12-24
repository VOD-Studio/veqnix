package com.lxq.cloud.module.music.provider;

import java.util.List;
import java.util.Locale;

/**
 * 音质档位（与 kite-player 的 Quality 一致）与通用 URL 处理。
 *
 * @author lxq
 */
public final class MusicQuality
{
    public static final List<String> LEVELS = List.of("standard", "exhigh", "lossless", "hires");

    private MusicQuality()
    {
    }

    /** 非法值按 exhigh 处理 */
    public static String normalize(String quality)
    {
        String value = quality == null ? "" : quality.strip().toLowerCase(Locale.ROOT);
        return LEVELS.contains(value) ? value : "exhigh";
    }

    /** 取两者较低的音质；quality 为空时返回空（上游没给音质信息） */
    public static String cap(String quality, String cap)
    {
        if (quality == null || !LEVELS.contains(quality))
        {
            return null;
        }
        return LEVELS.get(Math.min(LEVELS.indexOf(quality), LEVELS.indexOf(normalize(cap))));
    }

    /** 平台图片/直链多为 http，https 站点下会被当作混合内容；网易云 CDN 支持 https */
    public static String https(String url)
    {
        if (url != null && url.startsWith("http://"))
        {
            return "https://" + url.substring(7);
        }
        return url == null ? "" : url;
    }
}
