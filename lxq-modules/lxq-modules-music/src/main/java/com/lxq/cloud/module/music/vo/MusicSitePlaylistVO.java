package com.lxq.cloud.module.music.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 后台站点歌单。
 *
 * @author lxq
 */
@Data
public class MusicSitePlaylistVO
{
    private Long id;

    private String provider;

    private String providerName;

    /** 平台原生歌单 ID */
    private String playlistId;

    private String name;

    private String coverUrl;

    private Integer trackCount;

    private Integer sort;

    private Integer enabled;

    private String remark;

    private LocalDateTime syncTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
