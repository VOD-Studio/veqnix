package com.lxq.cloud.module.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 站点歌单：门户悬浮播放器的播放列表来源，同时是匿名访客可播内容的白名单。
 *
 * @author lxq
 */
@Data
@TableName("music_site_playlist")
public class MusicSitePlaylist implements Serializable
{
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 平台编码 */
    private String provider;

    /** 平台原生歌单 ID（对外 ID 由 MusicId.format(provider, playlistId) 得到） */
    private String playlistId;

    /** 名称/封面/曲目数为同步快照，便于后台列表展示；播放器每次实时读取 */
    private String name;

    private String coverUrl;

    private Integer trackCount;

    private Integer sort;

    private Integer enabled;

    private String remark;

    private LocalDateTime syncTime;

    private String createBy;

    private LocalDateTime createTime;

    private String updateBy;

    private LocalDateTime updateTime;
}
