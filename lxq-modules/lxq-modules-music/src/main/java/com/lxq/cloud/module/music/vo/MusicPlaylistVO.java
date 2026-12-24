package com.lxq.cloud.module.music.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 歌单（前 5 个字段与 kite-player 的 Playlist 一致；creator/playCount 供音乐页展示，播放器忽略）。
 *
 * @author lxq
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MusicPlaylistVO
{
    private String id;

    private String name;

    private String cover;

    private int trackCount;

    private List<MusicTrackVO> tracks;

    private String creator;

    private Long playCount;

    public MusicPlaylistVO withTracks(List<MusicTrackVO> newTracks)
    {
        MusicPlaylistVO copy = new MusicPlaylistVO();
        copy.id = id;
        copy.name = name;
        copy.cover = cover;
        copy.trackCount = trackCount;
        copy.creator = creator;
        copy.playCount = playCount;
        copy.tracks = newTracks == null ? null : new ArrayList<>(newTracks);
        return copy;
    }
}
