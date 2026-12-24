package com.lxq.cloud.module.music.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 门户播放器启动配置（匿名可取）：服务未接入时 enabled=false，播放器整体不渲染；
 * 站点歌单为空时播放器照常渲染（音乐页点播仍可用），只是没有预置播放列表。
 *
 * @author lxq
 */
@Data
public class MusicPortalConfigVO
{
    private boolean enabled;

    /** 站点歌单 ID，按排序；即播放器 playlists 属性 */
    private List<String> playlists = new ArrayList<>();

    private String quality;
}
