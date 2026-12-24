package com.lxq.cloud.module.ai.knowledge.util;

import com.lxq.cloud.module.ai.knowledge.util.ChunkKit.Piece;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 分片入口：按 {@link ChunkOptions#strategy()} 选策略切成 {@link Piece}，再统一装配成最终入库内容。
 *
 * <p>全部是纯函数（无 Spring 依赖）。"整块 ≤ 分片长度"由 {@link ChunkKit#assemble} 兜底，
 * 各策略只需保证正文不超过 {@link ChunkOptions#bodyMax()}。</p>
 *
 * @author lxq
 */
public final class Chunkers
{
    /** 递归切分的分隔符层级：先大后小，越靠后越细 */
    private static final String[] RECURSIVE_SEPARATORS = {"\n\n", "\n", "。", "！", "？", "；", "!", "?", ";", "，", ",", " "};

    /** 问答对：Q: / Q1. / 问： / 问题： 开头，或以问号结尾的 Markdown 标题 */
    private static final Pattern QA_QUESTION = Pattern.compile("^\\s*(?:[Qq]|问题?)\\s*\\d*\\s*[:：.、)）]\\s*\\S.*$");

    private static final Pattern QA_HEADING_QUESTION = Pattern.compile("^#{1,6}\\s+.*[?？]\\s*$");

    private Chunkers()
    {
    }

    /**
     * @param docTitle 文档标题（路径根，开启前缀时写进每块）
     * @param rawText  抽取出的全文
     * @param markdown 是否 Markdown 文件（影响段落合并/按标题两种策略的结构识别）
     * @return 最终入库内容；全文为空返回空列表
     * @throws IllegalStateException 分片数超限，或问答对策略没找到问答格式（消息可直接展示）
     */
    public static List<String> chunk(String docTitle, String rawText, boolean markdown, ChunkOptions options)
    {
        String text = options.strategy() == ChunkStrategy.SEPARATOR ? ChunkKit.normalizeLight(rawText) : ChunkKit.normalize(rawText);
        if (text.isBlank())
        {
            return List.of();
        }
        String root = docTitle == null ? "" : docTitle.strip();
        List<Piece> pieces = switch (options.strategy())
        {
            case PARAGRAPH -> TextChunker.pieces(root, text, markdown, options);
            case RECURSIVE -> recursive(root, text, options);
            case SENTENCE -> sentence(root, text, options);
            case FIXED -> fixed(root, text, options);
            case HEADING -> HeadingChunker.pieces(root, text, markdown, options);
            case SEPARATOR -> separator(root, text, options);
            case QA -> qa(root, text, options);
            // EXCEL 走 SpreadsheetChunkService 的结构化通道（ExcelChunker），到这里的只可能是
            // 调度层的防御回落（非 Excel 文件误配了 EXCEL 策略）——按段落合并语义处理纯文本
            case EXCEL -> TextChunker.pieces(root, text, markdown, options);
        };
        return ChunkKit.assemble(pieces, options);
    }

    // ---------------------------------------------------------------- 固定长度

    private static List<Piece> fixed(String root, String text, ChunkOptions options)
    {
        List<Piece> pieces = new ArrayList<>();
        for (String part : ChunkKit.hardSlice(text, options.bodyMax()))
        {
            pieces.add(new Piece(root, part, false));
        }
        return pieces;
    }

    // ---------------------------------------------------------------- 递归字符切分

    private static List<Piece> recursive(String root, String text, ChunkOptions options)
    {
        List<Piece> pieces = new ArrayList<>();
        for (String part : recursiveSplit(text, options.bodyMax(), 0))
        {
            pieces.add(new Piece(root, part, false));
        }
        return pieces;
    }

    static List<String> recursiveSplit(String text, int max, int separatorIndex)
    {
        if (text.length() <= max)
        {
            String stripped = text.strip();
            return stripped.isEmpty() ? List.of() : List.of(stripped);
        }
        int index = separatorIndex;
        while (index < RECURSIVE_SEPARATORS.length && !text.contains(RECURSIVE_SEPARATORS[index]))
        {
            index++;
        }
        if (index >= RECURSIVE_SEPARATORS.length)
        {
            return ChunkKit.hardSlice(text, max);
        }
        List<String> merged = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String part : splitKeepingSeparator(text, RECURSIVE_SEPARATORS[index]))
        {
            if (part.length() > max)
            {
                flush(merged, current);
                merged.addAll(recursiveSplit(part, max, index + 1));
            }
            else if (current.length() + part.length() <= max)
            {
                current.append(part);
            }
            else
            {
                flush(merged, current);
                current.append(part);
            }
        }
        flush(merged, current);
        return merged;
    }

    /** 按分隔符切开但把分隔符留在前一段末尾（句号不能丢） */
    private static List<String> splitKeepingSeparator(String text, String separator)
    {
        List<String> parts = new ArrayList<>();
        int from = 0;
        while (true)
        {
            int at = text.indexOf(separator, from);
            if (at < 0)
            {
                break;
            }
            parts.add(text.substring(from, at + separator.length()));
            from = at + separator.length();
        }
        if (from < text.length())
        {
            parts.add(text.substring(from));
        }
        return parts;
    }

    private static void flush(List<String> list, StringBuilder current)
    {
        String stripped = current.toString().strip();
        current.setLength(0);
        if (!stripped.isEmpty())
        {
            list.add(stripped);
        }
    }

    // ---------------------------------------------------------------- 按句聚合

    private static List<Piece> sentence(String root, String text, ChunkOptions options)
    {
        int max = options.bodyMax();
        List<Piece> pieces = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String sentence : ChunkKit.sentences(text))
        {
            if (sentence.length() > max)
            {
                emit(pieces, root, current);
                for (String part : ChunkKit.splitText(sentence, max))
                {
                    pieces.add(new Piece(root, part, false));
                }
                continue;
            }
            // 句末没有标点（被换行断开的句子）用换行连回去，保留原有版式
            String glue = current.length() == 0 ? "" : endsSentence(current) ? "" : "\n";
            if (current.length() + glue.length() + sentence.length() > max)
            {
                emit(pieces, root, current);
                glue = "";
            }
            current.append(glue).append(sentence);
        }
        emit(pieces, root, current);
        return pieces;
    }

    private static boolean endsSentence(StringBuilder sb)
    {
        return "。！？!?；;".indexOf(sb.charAt(sb.length() - 1)) >= 0;
    }

    private static void emit(List<Piece> pieces, String root, StringBuilder current)
    {
        String body = current.toString().strip();
        current.setLength(0);
        if (!body.isEmpty())
        {
            pieces.add(new Piece(root, body, false));
        }
    }

    // ---------------------------------------------------------------- 自定义分隔符

    private static List<Piece> separator(String root, String text, ChunkOptions options)
    {
        List<Piece> pieces = new ArrayList<>();
        for (String segment : text.split(Pattern.quote(options.separator()), -1))
        {
            String body = segment.strip();
            if (body.isEmpty())
            {
                continue;
            }
            // 用户划定的边界：一段一块，不合并、不加重叠；超长段落才在内部再切
            for (String part : body.length() <= options.bodyMax() ? List.of(body) : ChunkKit.splitText(body, options.bodyMax()))
            {
                pieces.add(new Piece(root, part, true));
            }
        }
        return pieces;
    }

    // ---------------------------------------------------------------- 问答对

    private static List<Piece> qa(String root, String text, ChunkOptions options)
    {
        int max = options.bodyMax();
        List<String> units = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int questions = 0;
        for (String line : text.split("\n", -1))
        {
            if (isQuestionLine(line))
            {
                String unit = current.toString().strip();
                if (!unit.isEmpty())
                {
                    units.add(unit);
                }
                current.setLength(0);
                questions++;
            }
            current.append(line).append('\n');
        }
        String last = current.toString().strip();
        if (!last.isEmpty())
        {
            units.add(last);
        }
        if (questions == 0)
        {
            throw new IllegalStateException("未识别到问答对：请让每个问题以「Q:」「问：」「问题：」开头，或使用以问号结尾的 Markdown 标题");
        }
        List<Piece> pieces = new ArrayList<>();
        for (String unit : units)
        {
            if (unit.length() <= max)
            {
                pieces.add(new Piece(root, unit, true));
                continue;
            }
            // 答案超长：每一段都带上问题行，保证单独被检索到时也知道在回答什么
            int newline = unit.indexOf('\n');
            String question = newline < 0 ? "" : unit.substring(0, newline).strip();
            if (!isQuestionLine(question) || question.length() > max - ChunkOptions.MIN_BODY)
            {
                for (String part : ChunkKit.splitText(unit, max))
                {
                    pieces.add(new Piece(root, part, true));
                }
                continue;
            }
            String answer = unit.substring(newline + 1).strip();
            for (String part : ChunkKit.splitText(answer, max - question.length() - 1))
            {
                pieces.add(new Piece(root, question + "\n" + part, true));
            }
        }
        return pieces;
    }

    static boolean isQuestionLine(String line)
    {
        String trimmed = line.strip();
        if (trimmed.isEmpty() || trimmed.length() > 200)
        {
            return false;
        }
        Matcher heading = QA_HEADING_QUESTION.matcher(trimmed);
        return QA_QUESTION.matcher(trimmed).matches() || heading.matches();
    }
}
