package com.lxq.cloud.module.im.service;

import com.lxq.cloud.module.im.mapper.ImMusicShareMapper;
import com.lxq.cloud.module.im.vo.ImMusicShareVO;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ImMusicShareServiceTest
{
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 12, 24, 9, 0);

    private final ImMusicShareMapper mapper = mock(ImMusicShareMapper.class);
    private final ImMusicShareService service = new ImMusicShareService(mapper);

    @Test
    void mergesBothSourcesAndKeepsTheLatestShareOfEachSong()
    {
        when(mapper.selectDirect(eq(7L), any(), anyInt())).thenReturn(List.of(
                share(1, TIME.plusHours(2), "分享歌曲：夜航\n歌手：甲、乙\n时长：4:05\nhttps://music.163.com/song?id=11"),
                share(2, TIME, "分享歌曲：逆浪\r\n歌手：\r\nhttps://music.163.com/song?id=22")));
        when(mapper.selectGroups(eq(7L), any(), anyInt())).thenReturn(List.of(
                share(3, TIME.plusHours(1), "分享歌曲：夜航\n歌手：甲、乙\nhttps://music.163.com/song?id=11")));

        List<ImMusicShareVO> songs = service.recent(7L, 20);

        assertThat(songs).extracting(ImMusicShareVO::getMsgId).containsExactly(1L, 2L);
        assertThat(songs.get(0)).extracting("trackId", "title", "artist", "duration").containsExactly("11", "夜航", "甲、乙", "4:05");
        assertThat(songs.get(1)).extracting("trackId", "artist", "duration").containsExactly("22", "", "");
        assertThat(service.recent(7L, 0)).hasSize(1);
    }

    @Test
    void ignoresTextThatOnlyLooksLikeAShare()
    {
        when(mapper.selectDirect(eq(7L), any(), anyInt())).thenReturn(List.of(
                share(1, TIME, "分享歌曲：夜航，很好听"),
                share(2, TIME, "分享歌曲：夜航\n歌手：甲\nhttps://evil.example/song?id=11"),
                share(3, TIME, "分享歌曲：夜航\n歌手：甲\nhttps://music.163.com/song?id=11\n快听")));
        assertThat(service.recent(7L, 20)).isEmpty();
    }

    private static ImMusicShareVO share(long msgId, LocalDateTime time, String content)
    {
        ImMusicShareVO share = new ImMusicShareVO();
        share.setMsgId(msgId);
        share.setSendTime(time);
        share.setContent(content);
        return share;
    }
}
