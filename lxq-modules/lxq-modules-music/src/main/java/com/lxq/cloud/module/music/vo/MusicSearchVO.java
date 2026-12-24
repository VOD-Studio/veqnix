package com.lxq.cloud.module.music.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 搜索结果：type=song 填 songs，type=playlist 填 playlists（歌单不含曲目，点开再取）。
 *
 * @author lxq
 */
@Data
public class MusicSearchVO
{
    private String type;

    private int total;

    private List<MusicTrackVO> songs = new ArrayList<>();

    private List<MusicPlaylistVO> playlists = new ArrayList<>();
}
