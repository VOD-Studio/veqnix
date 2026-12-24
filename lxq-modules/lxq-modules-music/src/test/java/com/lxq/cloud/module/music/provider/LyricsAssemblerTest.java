package com.lxq.cloud.module.music.provider;

import com.lxq.cloud.module.music.vo.MusicLyricsVO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LyricsAssemblerTest
{
    @Test
    void lrcParserHandlesMultiTagsFractionsAndCredits()
    {
        TreeMap<Long, String> lines = LyricsAssembler.parseLrc("""
                [ti:海阔天空]
                {"t":0,"c":[{"tx":"作词: "},{"tx":"黄家驹"}]}
                [00:12.5]今天我
                [00:15.34][01:20.340]寒夜里看雪飘过
                [00:20.00]
                """);
        assertEquals("作词: 黄家驹", lines.get(0L));
        assertEquals("今天我", lines.get(12500L));
        assertEquals("寒夜里看雪飘过", lines.get(15340L));
        assertEquals("寒夜里看雪飘过", lines.get(80340L));
        assertFalse(lines.containsKey(20000L), "空行丢弃");
        assertEquals(4, lines.size());
    }

    @Test
    void lrcFallbackAlignsTranslationWithinTolerance()
    {
        MusicLyricsVO vo = LyricsAssembler.assemble(LyricsAssembler.Source.lrcOnly(
                "[00:01.00]Hello\n[00:05.00]World", "[00:01.20]你好\n[00:09.00]远处的行", ""));
        assertEquals(2, vo.getLines().size());
        assertEquals("你好", vo.getLines().get(0).getTranslation());
        assertNull(vo.getLines().get(1).getTranslation(), "超出 500ms 不对齐");
        assertFalse(vo.isInstrumental());
    }

    @Test
    void wordLyricPreferredTranslationFallsBackToLrcAndChorusFiltered()
    {
        LyricsAssembler.WordLine line = new LyricsAssembler.WordLine(13010, 4780, "从不",
                List.of(new LyricsAssembler.Word(13010, 520, "从"), new LyricsAssembler.Word(13530, 400, "不")));
        MusicLyricsVO vo = LyricsAssembler.assemble(new LyricsAssembler.Source("[00:13.01]从不", "[00:13.01]never",
                "", List.of(line), List.of(), List.of(),
                List.of(new LyricsAssembler.Chorus(63965, 111475), new LyricsAssembler.Chorus(5, 5))));
        MusicLyricsVO.Line first = vo.getLines().get(0);
        assertEquals(13010, first.getTime());
        assertEquals(4780L, first.getDuration());
        assertEquals(2, first.getWords().size());
        assertEquals("never", first.getTranslation());
        assertEquals(1, vo.getChorus().size(), "零长度副歌丢弃");
    }

    @Test
    void emptyIsInstrumental()
    {
        assertTrue(LyricsAssembler.assemble(LyricsAssembler.Source.lrcOnly("", "", "")).isInstrumental());
        assertTrue(LyricsAssembler.assemble(LyricsAssembler.Source.lrcOnly("[00:00.00]纯音乐，请欣赏", "", "")).isInstrumental());
    }

    @Test
    void qualityHelpers()
    {
        assertEquals("exhigh", MusicQuality.normalize("bogus"));
        assertEquals("standard", MusicQuality.cap("hires", "standard"));
        assertNull(MusicQuality.cap(null, "hires"));
        assertEquals("https://a/b", MusicQuality.https("http://a/b"));
        assertEquals("", MusicQuality.https(null));
    }
}
