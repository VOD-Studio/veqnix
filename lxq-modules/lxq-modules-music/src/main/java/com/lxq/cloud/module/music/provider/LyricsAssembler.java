package com.lxq.cloud.module.music.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.music.vo.MusicLyricsVO;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 歌词合并（与平台无关）：优先逐字歌词（卡拉 OK 高亮），翻译/音译按行号或时间对齐；没有逐字时退化为 LRC 逐行。
 * 输出 kite-player 的 Lyrics 结构。各平台只需把自家格式解析成 LRC 文本 + {@link WordLine} 列表即可复用。
 *
 * @author lxq
 */
public final class LyricsAssembler
{
    private static final Pattern LRC_TIME = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");

    private static final ObjectMapper JSON = new ObjectMapper();

    private LyricsAssembler()
    {
    }

    public record Word(long startMs, long durationMs, String text)
    {
    }

    public record WordLine(long startMs, long durationMs, String content, List<Word> words)
    {
    }

    public record Chorus(long startMs, long endMs)
    {
    }

    /** 歌词原料：LRC 三件套 + 逐字三件套（可空列表）+ 副歌段 */
    public record Source(String lrc, String translated, String romanized, List<WordLine> words,
            List<WordLine> wordsTranslated, List<WordLine> wordsRomanized, List<Chorus> chorus)
    {
        public static Source lrcOnly(String lrc, String translated, String romanized)
        {
            return new Source(lrc, translated, romanized, List.of(), List.of(), List.of(), List.of());
        }
    }

    public static MusicLyricsVO assemble(Source source)
    {
        MusicLyricsVO result = new MusicLyricsVO();
        TreeMap<Long, String> translated = parseLrc(source.translated());
        TreeMap<Long, String> romanized = parseLrc(source.romanized());

        List<WordLine> words = source.words() == null ? List.of() : source.words();
        if (!words.isEmpty())
        {
            for (int i = 0; i < words.size(); i++)
            {
                WordLine wordLine = words.get(i);
                MusicLyricsVO.Line line = new MusicLyricsVO.Line();
                line.setTime(wordLine.startMs());
                line.setDuration(wordLine.durationMs() > 0 ? wordLine.durationMs() : null);
                List<MusicLyricsVO.Word> out = new ArrayList<>();
                StringBuilder text = new StringBuilder();
                for (Word word : wordLine.words())
                {
                    MusicLyricsVO.Word w = new MusicLyricsVO.Word();
                    w.setTime(word.startMs());
                    w.setDuration(word.durationMs());
                    w.setText(word.text());
                    out.add(w);
                    text.append(word.text());
                }
                String content = wordLine.content() == null || wordLine.content().isEmpty() ? text.toString() : wordLine.content();
                line.setText(content);
                line.setWords(out.isEmpty() ? null : out);
                line.setTranslation(aligned(source.wordsTranslated(), i, translated, line.getTime()));
                line.setRomanized(aligned(source.wordsRomanized(), i, romanized, line.getTime()));
                result.getLines().add(line);
            }
        }
        else
        {
            for (Map.Entry<Long, String> entry : parseLrc(source.lrc()).entrySet())
            {
                MusicLyricsVO.Line line = new MusicLyricsVO.Line();
                line.setTime(entry.getKey());
                line.setText(entry.getValue());
                line.setTranslation(nearest(translated, entry.getKey()));
                line.setRomanized(nearest(romanized, entry.getKey()));
                result.getLines().add(line);
            }
        }

        for (Chorus chorus : source.chorus() == null ? List.<Chorus>of() : source.chorus())
        {
            if (chorus.endMs() > chorus.startMs())
            {
                MusicLyricsVO.Chorus item = new MusicLyricsVO.Chorus();
                item.setStart(chorus.startMs());
                item.setEnd(chorus.endMs());
                result.getChorus().add(item);
            }
        }

        String lrc = source.lrc() == null ? "" : source.lrc();
        result.setInstrumental(result.getLines().isEmpty()
                || (result.getLines().size() <= 2 && lrc.contains("纯音乐")));
        return result;
    }

    /**
     * 解析 LRC：一行多个时间标签、毫秒 1~3 位、网易云 JSON 署名行（{"t":0,"c":[{"tx":"作词: "}]}）；
     * 元数据标签（[ti:]、[by:]）与空行丢弃。同一时间戳后出现的覆盖先出现的。
     */
    public static TreeMap<Long, String> parseLrc(String lrc)
    {
        TreeMap<Long, String> lines = new TreeMap<>();
        if (lrc == null || lrc.isBlank())
        {
            return lines;
        }
        for (String raw : lrc.split("\\r?\\n"))
        {
            String row = raw.strip();
            if (row.isEmpty())
            {
                continue;
            }
            if (row.startsWith("{"))
            {
                parseCreditLine(row, lines);
                continue;
            }
            Matcher matcher = LRC_TIME.matcher(row);
            List<Long> times = new ArrayList<>();
            int end = 0;
            while (matcher.find() && matcher.start() == end)
            {
                long minutes = Long.parseLong(matcher.group(1));
                long seconds = Long.parseLong(matcher.group(2));
                String fraction = matcher.group(3);
                long millis = 0;
                if (fraction != null)
                {
                    millis = Long.parseLong(fraction);
                    millis = fraction.length() == 1 ? millis * 100 : fraction.length() == 2 ? millis * 10 : millis;
                }
                times.add(minutes * 60_000 + seconds * 1000 + millis);
                end = matcher.end();
            }
            String text = row.substring(end).strip();
            if (times.isEmpty() || text.isEmpty())
            {
                continue;
            }
            for (Long time : times)
            {
                lines.put(time, text);
            }
        }
        return lines;
    }

    private static void parseCreditLine(String row, TreeMap<Long, String> lines)
    {
        try
        {
            JsonNode node = JSON.readTree(row);
            StringBuilder text = new StringBuilder();
            for (JsonNode piece : node.path("c"))
            {
                text.append(piece.path("tx").asText(""));
            }
            String value = text.toString().strip();
            if (!value.isEmpty())
            {
                lines.put(node.path("t").asLong(0), value);
            }
        }
        catch (Exception ignored)
        {
            // 不是合法署名行就跳过
        }
    }

    private static String aligned(List<WordLine> lines, int index, TreeMap<Long, String> fallback, long time)
    {
        if (lines != null && index < lines.size())
        {
            WordLine line = lines.get(index);
            String content = line.content();
            if (content == null || content.isEmpty())
            {
                StringBuilder text = new StringBuilder();
                line.words().forEach(w -> text.append(w.text()));
                content = text.toString();
            }
            if (!content.isBlank())
            {
                return content.strip();
            }
        }
        return nearest(fallback, time);
    }

    /** 翻译行与原文时间戳通常一致，个别差几十毫秒：取 ±500ms 内最近的一行 */
    private static String nearest(TreeMap<Long, String> lines, long time)
    {
        if (lines.isEmpty())
        {
            return null;
        }
        Map.Entry<Long, String> floor = lines.floorEntry(time);
        Map.Entry<Long, String> ceiling = lines.ceilingEntry(time);
        Map.Entry<Long, String> best = floor;
        if (best == null || (ceiling != null && ceiling.getKey() - time < time - best.getKey()))
        {
            best = ceiling;
        }
        if (best == null || Math.abs(best.getKey() - time) > 500)
        {
            return null;
        }
        String value = best.getValue().strip();
        return value.isEmpty() ? null : value;
    }
}
