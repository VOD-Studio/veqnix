package com.lxq.cloud.module.music.provider;

import com.lxq.common.core.exception.ServiceException;

import java.util.regex.Pattern;

/**
 * 跨平台资源 ID（歌曲/歌单/专辑/歌手共用规则）。
 *
 * <p>对外 ID 统一为字符串：网易云保持裸 ID（"347230"，兼容存量链接、播放器本地队列与站点歌单数据），
 * 其他平台带前缀（"qq:002xxx"、"kugou:abc"）。前端只把 ID 原样回传，不需要理解格式。</p>
 *
 * @author lxq
 */
public record MusicId(String provider, String rawId)
{
    public static final String NETEASE = "netease";

    private static final Pattern PROVIDER = Pattern.compile("[a-z][a-z0-9]{1,15}");

    /** 平台原生 ID 允许的字符（QQ 的 mid、酷狗 hash 均为字母数字） */
    private static final Pattern RAW = Pattern.compile("[A-Za-z0-9_\\-]{1,64}");

    public static MusicId parse(String value)
    {
        String text = value == null ? "" : value.strip();
        int colon = text.indexOf(':');
        MusicId id = colon < 0 ? new MusicId(NETEASE, text)
                : new MusicId(text.substring(0, colon), text.substring(colon + 1));
        if (!PROVIDER.matcher(id.provider).matches() || !RAW.matcher(id.rawId).matches())
        {
            throw new ServiceException("ID 不合法", 400);
        }
        return id;
    }

    public static MusicId of(String provider, String rawId)
    {
        return new MusicId(provider, rawId);
    }

    /** 对外 ID：网易云裸 ID，其余带平台前缀 */
    public static String format(String provider, String rawId)
    {
        return NETEASE.equals(provider) ? rawId : provider + ":" + rawId;
    }

    @Override
    public String toString()
    {
        return format(provider, rawId);
    }
}
