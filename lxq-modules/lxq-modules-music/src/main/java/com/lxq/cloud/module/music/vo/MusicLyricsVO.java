package com.lxq.cloud.module.music.vo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 歌词（与 kite-player 的 Lyrics 一致：原文/翻译/音译/逐字时间已合并，单位毫秒）。
 *
 * @author lxq
 */
@Data
public class MusicLyricsVO
{
    private List<Line> lines = new ArrayList<>();

    private List<Chorus> chorus = new ArrayList<>();

    private boolean instrumental;

    /** 增强信息（逐字/副歌）因上游故障缺失：只短时缓存，恢复后重新拉全（不下发前端） */
    @JsonIgnore
    private boolean partial;

    @Data
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public static class Line
    {
        @JsonInclude(JsonInclude.Include.ALWAYS)
        private long time;

        private Long duration;

        @JsonInclude(JsonInclude.Include.ALWAYS)
        private String text = "";

        private String translation;

        private String romanized;

        private List<Word> words;
    }

    @Data
    public static class Word
    {
        private long time;

        private long duration;

        private String text;
    }

    @Data
    public static class Chorus
    {
        private long start;

        private long end;
    }
}
