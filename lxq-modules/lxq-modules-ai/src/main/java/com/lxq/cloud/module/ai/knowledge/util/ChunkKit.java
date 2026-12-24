package com.lxq.cloud.module.ai.knowledge.util;

import java.util.ArrayList;
import java.util.List;

/**
 * 各分片策略共用的纯函数：文本规整、句子感知的硬切、重叠尾部、最终装配（前缀 + 重叠 + 正文）。
 *
 * <p>分工：每个策略只负责把全文切成 {@link Piece}（章节路径 + 正文，正文已保证 ≤ bodyMax），
 * 统一由 {@link #assemble} 加上【路径前缀】与块间重叠并做长度兜底，所以"整块 ≤ 分片长度"的保证只在这一处。</p>
 *
 * @author lxq
 */
public final class ChunkKit
{
    /** 单文档分片数上限（防一个超大文档把库撑爆） */
    public static final int MAX_CHUNKS = 2000;

    private static final String SENTENCE_END = "。！？!?；;";

    private ChunkKit()
    {
    }

    /**
     * 策略切出的一段。
     *
     * @param path      章节路径（含文档标题；装配时按预算取末尾、按开关决定是否输出）
     * @param body      正文
     * @param noOverlap 为 true 时它与相邻块之间不加重叠（表格、问答对等语义独立的单元）
     */
    public record Piece(String path, String body, boolean noOverlap)
    {
    }

    // ---------------------------------------------------------------- 规整

    /** CRLF→LF、分页符当段落分隔、去控制字符、去行尾空白、压缩连续空行 */
    public static String normalize(String raw)
    {
        if (raw == null)
        {
            return "";
        }
        String s = raw.replace("\r\n", "\n").replace('\r', '\n').replace("\f", "\n\n");
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++)
        {
            char c = s.charAt(i);
            if (c == '\n' || c == '\t' || c >= 0x20 && c != 0x7f && c != 0xfeff)
            {
                sb.append(c);
            }
        }
        StringBuilder out = new StringBuilder(sb.length());
        for (String line : sb.toString().split("\n", -1))
        {
            out.append(stripTrailing(line)).append('\n');
        }
        return out.toString().replaceAll("\n{3,}", "\n\n").strip();
    }

    /**
     * 轻量规整（自定义分隔符策略用）：只处理换行符/控制字符/行尾空白，<b>保留连续空行</b>——
     * 分隔符可能就是三个连续换行这类空行组合，压缩空行会让它永远匹配不上。
     */
    public static String normalizeLight(String raw)
    {
        if (raw == null)
        {
            return "";
        }
        String s = raw.replace("\r\n", "\n").replace('\r', '\n').replace("\f", "\n\n");
        StringBuilder out = new StringBuilder(s.length());
        for (String line : s.split("\n", -1))
        {
            StringBuilder clean = new StringBuilder(line.length());
            for (int i = 0; i < line.length(); i++)
            {
                char c = line.charAt(i);
                if (c == '\t' || c >= 0x20 && c != 0x7f && c != 0xfeff)
                {
                    clean.append(c);
                }
            }
            out.append(stripTrailing(clean.toString())).append('\n');
        }
        return out.toString().strip();
    }

    private static String stripTrailing(String line)
    {
        int end = line.length();
        while (end > 0 && Character.isWhitespace(line.charAt(end - 1)))
        {
            end--;
        }
        return line.substring(0, end);
    }

    // ---------------------------------------------------------------- 切分

    /** 超长文本：优先句末标点，其次换行，最后硬切；每段不超过 max，不拆代理对 */
    public static List<String> splitText(String text, int max)
    {
        List<String> parts = new ArrayList<>();
        int start = 0;
        int length = text.length();
        while (start < length)
        {
            int end = Math.min(start + max, length);
            if (end < length)
            {
                end = cutPoint(text, start, end);
            }
            if (end < length && Character.isHighSurrogate(text.charAt(end - 1)))
            {
                end--;
            }
            String part = text.substring(start, end).strip();
            if (!part.isEmpty())
            {
                parts.add(part);
            }
            start = end;
        }
        return parts;
    }

    /** 严格定长硬切（固定长度策略用）：每段恰好 max 字（最后一段除外），不拆代理对，不做句子感知 */
    public static List<String> hardSlice(String text, int max)
    {
        List<String> parts = new ArrayList<>();
        int start = 0;
        int length = text.length();
        while (start < length)
        {
            int end = Math.min(start + max, length);
            if (end < length && Character.isHighSurrogate(text.charAt(end - 1)))
            {
                end--;
            }
            String part = text.substring(start, end).strip();
            if (!part.isEmpty())
            {
                parts.add(part);
            }
            start = end;
        }
        return parts;
    }

    private static int cutPoint(String text, int start, int hardEnd)
    {
        int floor = start + (hardEnd - start) / 2;
        for (int i = hardEnd; i > floor; i--)
        {
            if (SENTENCE_END.indexOf(text.charAt(i - 1)) >= 0)
            {
                return i;
            }
        }
        for (int i = hardEnd; i > floor; i--)
        {
            if (text.charAt(i - 1) == '\n')
            {
                return i;
            }
        }
        for (int i = hardEnd; i > floor; i--)
        {
            if (text.charAt(i - 1) == ' ' || text.charAt(i - 1) == '\t')
            {
                return i;
            }
        }
        return hardEnd;
    }

    /** 句子集合：句末标点（含）或换行处断开，保留标点；空白句丢弃 */
    public static List<String> sentences(String text)
    {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < text.length(); i++)
        {
            char c = text.charAt(i);
            current.append(c);
            boolean end = SENTENCE_END.indexOf(c) >= 0 || c == '\n';
            // 连续的句末标点（……！！）归到同一句
            if (end && !(i + 1 < text.length() && SENTENCE_END.indexOf(text.charAt(i + 1)) >= 0))
            {
                addIfNotBlank(result, current);
            }
        }
        addIfNotBlank(result, current);
        return result;
    }

    private static void addIfNotBlank(List<String> list, StringBuilder sb)
    {
        String s = sb.toString().strip();
        sb.setLength(0);
        if (!s.isEmpty())
        {
            list.add(s);
        }
    }

    // ---------------------------------------------------------------- 装配

    public static String tail(String text, int max)
    {
        if (text.length() <= max)
        {
            return text;
        }
        int from = text.length() - max;
        if (Character.isLowSurrogate(text.charAt(from)))
        {
            from++;
        }
        return text.substring(from).strip();
    }

    /** 路径只保留末尾 max 字（最贴近正文的章节） */
    public static String trimPath(String path, int max)
    {
        if (path == null || path.isEmpty() || max <= 0)
        {
            return "";
        }
        return path.length() <= max ? path : path.substring(path.length() - max);
    }

    /**
     * 把策略切出的 Piece 装配成最终入库内容：【路径】+ 与上一块的重叠 + 正文；整块超过分片长度时先丢重叠、再截断。
     *
     * @throws IllegalStateException 分片数超过 {@link #MAX_CHUNKS}
     */
    public static List<String> assemble(List<Piece> pieces, ChunkOptions options)
    {
        List<String> result = new ArrayList<>(pieces.size());
        int overlapLimit = options.effectiveOverlap();
        for (int i = 0; i < pieces.size(); i++)
        {
            Piece piece = pieces.get(i);
            String overlap = "";
            if (overlapLimit > 0 && i > 0 && !piece.noOverlap() && !pieces.get(i - 1).noOverlap())
            {
                overlap = tail(pieces.get(i - 1).body(), overlapLimit);
            }
            String path = options.prefix() ? trimPath(piece.path(), options.pathMax()) : "";
            String prefix = path.isEmpty() ? "" : "【" + path + "】\n";
            String content = prefix + overlap + (overlap.isEmpty() ? "" : "\n") + piece.body();
            if (content.length() > options.chunkSize())
            {
                content = prefix + piece.body();
                if (content.length() > options.chunkSize())
                {
                    int end = options.chunkSize();
                    if (Character.isHighSurrogate(content.charAt(end - 1)))
                    {
                        end--;
                    }
                    content = content.substring(0, end);
                }
            }
            result.add(content);
            if (result.size() > MAX_CHUNKS)
            {
                throw new IllegalStateException("文档过长：分片数超过 " + MAX_CHUNKS + " 块上限，请拆分后再上传或调大分片长度");
            }
        }
        return result;
    }
}
