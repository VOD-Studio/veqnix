package com.lxq.cloud.module.im.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 聊天链接卡片元数据（仿企业微信链接解析预览）。
 *
 * @author lxq
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImLinkPreviewVO
{
    private String url;
    private String canonicalUrl;
    private String title;
    private String description;
    private String siteName;
    private String domain;
    private String favicon;
    private String image;
    private boolean resolved;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Music music;

    public ImLinkPreviewVO(String url, String canonicalUrl, String title, String description,
                           String siteName, String domain, String favicon, String image, boolean resolved)
    {
        this(url, canonicalUrl, title, description, siteName, domain, favicon, image, resolved, null);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Music(String provider, String trackId, String audioUrl, String embedUrl, String artist, Integer durationSeconds)
    {
        public Music(String provider, String trackId, String audioUrl, String embedUrl)
        {
            this(provider, trackId, audioUrl, embedUrl, null, null);
        }
    }
}
