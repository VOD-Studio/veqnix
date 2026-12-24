package com.lxq.cloud.module.music.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 单曲（字段与 @violetjs/kite-player 的 Track 一一对应，前端数据源原样交给播放核心）。
 *
 * <p>stream 为本服务签名播放地址的相对路径（/api/music/stream/…），前端补全为绝对地址；
 * 签名过期后播放器出错时会经数据源 track(id) 重新换取。</p>
 *
 * @author lxq
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MusicTrackVO
{
    private String id;

    private String title;

    private List<Artist> artists = new ArrayList<>();

    private Album album = new Album();

    private long durationMs;

    /** free / vip / paid */
    private String access;

    private boolean playable;

    private Boolean trial;

    /** 已验证的单曲无法播放原因。搜索等批量结果不逐首请求播放权益。 */
    private PlaybackIssue playbackIssue;

    private String stream;

    private String lyrics;

    /** standard / exhigh / lossless / hires；上游没给时省略 */
    private String quality;

    public record PlaybackIssue(String code, String message)
    {
    }

    @Data
    public static class Artist
    {
        private String id;

        private String name;
    }

    @Data
    public static class Album
    {
        private String id = "";

        private String name = "";

        private String cover = "";
    }

    /** 浅拷贝：缓存里的曲目不带签名，按请求者身份各自签发 stream */
    public MusicTrackVO copy()
    {
        MusicTrackVO copy = new MusicTrackVO();
        copy.id = id;
        copy.title = title;
        copy.artists = artists;
        copy.album = album;
        copy.durationMs = durationMs;
        copy.access = access;
        copy.playable = playable;
        copy.trial = trial;
        copy.playbackIssue = playbackIssue;
        copy.stream = stream;
        copy.lyrics = lyrics;
        copy.quality = quality;
        return copy;
    }
}
