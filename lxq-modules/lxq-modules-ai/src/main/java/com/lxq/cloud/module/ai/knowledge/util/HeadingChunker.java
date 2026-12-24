package com.lxq.cloud.module.ai.knowledge.util;

import com.lxq.cloud.module.ai.knowledge.util.ChunkKit.Piece;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「按标题分段」策略：一个标题连同它下面的内容为一块。
 *
 * <p>标题识别：Markdown 文件认 {@code # ~ ######}（跳过代码块）；其他文件按中文公文/手册常见的编号样式识别——
 * 「第X章/篇/部」「第X节」「第X条」「一、」「（一）」「1」「1.1」「1.1.1」。
 * 一份文档往往只用其中几种，所以层级<b>按样式首次出现的先后</b>定：先出现的样式是一级，其次二级……，
 * 不依赖"章一定大于节"这类假设。编号样式的行必须是短行且不以句号结尾（避免把"1. 请于三日内提交。"这种列表项当标题），
 * 「第X条」例外——法规里整条就是一个单元。</p>
 *
 * <p>切分：遇到层级 ≤ {@link ChunkOptions#headingLevel()} 的标题就开新块，更深的小标题并入上一块。
 * 只有标题没有内容的块并入下一块；超长的块再交给段落合并策略细分。</p>
 *
 * @author lxq
 */
final class HeadingChunker
{
    private static final Pattern MARKDOWN_HEADING = Pattern.compile("^(#{1,6})\\s+(.+?)\\s*#*\\s*$");

    private static final String CN_NUM = "[零一二三四五六七八九十百千\\d]+";

    /** 样式编号 → 识别规则；条目顺序即样式 id */
    private static final Pattern[] STYLES = {
            Pattern.compile("^第" + CN_NUM + "[章篇部]\\s*.*$"),
            Pattern.compile("^第" + CN_NUM + "节\\s*.*$"),
            Pattern.compile("^第" + CN_NUM + "条\\s*.*$"),
            Pattern.compile("^[一二三四五六七八九十]+、\\s*.+$"),
            Pattern.compile("^[（(][一二三四五六七八九十]+[）)]\\s*.+$"),
            Pattern.compile("^\\d{1,2}(?:[.、．]|\\s)\\s*[^\\d.\\s].*$"),
            Pattern.compile("^\\d{1,2}\\.\\d{1,2}(?:[.、．]|\\s)\\s*[^\\d.\\s].*$"),
            Pattern.compile("^\\d{1,2}\\.\\d{1,2}\\.\\d{1,2}(?:[.、．]|\\s)\\s*[^\\d.\\s].*$"),
    };

    private static final int STYLE_ARTICLE = 2;

    private static final int HEADING_MAX_LENGTH = 50;

    private HeadingChunker()
    {
    }

    /** @param standalone 标题行本身就是完整内容（法规的「第X条」），没有下文也不能并入下一块 */
    private record Heading(int level, String text, boolean standalone)
    {
    }

    private record Section(Heading heading, String path, StringBuilder body)
    {
    }

    static List<Piece> pieces(String root, String text, boolean markdown, ChunkOptions options)
    {
        List<Section> sections = markdown ? scanMarkdown(root, text, options) : scanPlain(root, text, options);
        List<Piece> pieces = new ArrayList<>();
        String carry = "";
        for (Section section : sections)
        {
            String body = (carry.isEmpty() ? "" : carry + "\n") + section.body().toString().strip();
            carry = "";
            String own = section.heading() == null ? "" : section.heading().text();
            // 只有标题行没有内容：并入下一块，避免出现一堆只有标题的碎块
            if (section.heading() != null && !section.heading().standalone() && body.strip().equals(own)
                    && section != sections.get(sections.size() - 1))
            {
                carry = body;
                continue;
            }
            if (body.isBlank())
            {
                continue;
            }
            if (body.length() <= options.bodyMax())
            {
                pieces.add(new Piece(section.path(), body, true));
            }
            else
            {
                // 超长章节：交给段落合并细分（保留表格/代码块处理），路径带上本章标题
                String path = own.isEmpty() ? section.path() : join(section.path(), own);
                for (Piece piece : TextChunker.pieces(path, body, markdown, options))
                {
                    pieces.add(new Piece(piece.path(), piece.body(), true));
                }
            }
        }
        if (!carry.isBlank())
        {
            pieces.add(new Piece(root, carry, true));
        }
        return pieces;
    }

    // ---------------------------------------------------------------- 扫描

    private static List<Section> scanMarkdown(String root, String text, ChunkOptions options)
    {
        List<Section> sections = new ArrayList<>();
        String[] stack = new String[7];
        Section current = new Section(null, root, new StringBuilder());
        sections.add(current);
        boolean inFence = false;
        for (String line : text.split("\n", -1))
        {
            String trimmed = line.strip();
            if (trimmed.startsWith("```"))
            {
                inFence = !inFence;
                current.body().append(line).append('\n');
                continue;
            }
            Matcher m = inFence ? null : MARKDOWN_HEADING.matcher(trimmed);
            if (m != null && m.matches())
            {
                int level = m.group(1).length();
                if (level <= options.headingLevel())
                {
                    current = new Section(new Heading(level, trimmed, false), pathOf(root, stack, level), new StringBuilder());
                    sections.add(current);
                }
                stack[level] = m.group(2).strip();
                for (int deeper = level + 1; deeper < stack.length; deeper++)
                {
                    stack[deeper] = null;
                }
                // 标题行自己属于新块的正文（深层标题则属于当前块）
                current.body().append(line).append('\n');
                continue;
            }
            current.body().append(line).append('\n');
        }
        return sections;
    }

    private static List<Section> scanPlain(String root, String text, ChunkOptions options)
    {
        List<Section> sections = new ArrayList<>();
        String[] stack = new String[7];
        List<Integer> styleOrder = new ArrayList<>();
        Section current = new Section(null, root, new StringBuilder());
        sections.add(current);
        for (String line : text.split("\n", -1))
        {
            int style = styleOf(line.strip());
            if (style < 0)
            {
                current.body().append(line).append('\n');
                continue;
            }
            if (!styleOrder.contains(style))
            {
                styleOrder.add(style);
            }
            int level = Math.min(6, styleOrder.indexOf(style) + 1);
            String trimmed = line.strip();
            if (level <= options.headingLevel())
            {
                current = new Section(new Heading(level, trimmed, style == STYLE_ARTICLE), pathOf(root, stack, level), new StringBuilder());
                sections.add(current);
            }
            stack[level] = shorten(trimmed);
            for (int deeper = level + 1; deeper < stack.length; deeper++)
            {
                stack[deeper] = null;
            }
            current.body().append(line).append('\n');
        }
        return sections;
    }

    /** 该行属于哪种编号样式（-1 = 不是标题）。样式 id 即 {@link #STYLES} 下标 */
    static int styleOf(String line)
    {
        if (line.isEmpty())
        {
            return -1;
        }
        for (int i = 0; i < STYLES.length; i++)
        {
            if (!STYLES[i].matcher(line).matches())
            {
                continue;
            }
            if (i == STYLE_ARTICLE)
            {
                return i;
            }
            // 其余样式必须是短行且不以句末标点收尾，否则更像列表项/正文句
            if (line.length() > HEADING_MAX_LENGTH || "。！？!?；;，,".indexOf(line.charAt(line.length() - 1)) >= 0)
            {
                return -1;
            }
            return i;
        }
        return -1;
    }

    private static String pathOf(String root, String[] stack, int belowLevel)
    {
        List<String> parts = new ArrayList<>();
        if (!root.isEmpty())
        {
            parts.add(root);
        }
        for (int level = 1; level < belowLevel; level++)
        {
            String title = stack[level];
            if (title != null && !title.isEmpty() && !title.equals(root))
            {
                parts.add(title);
            }
        }
        return String.join(" > ", parts);
    }

    private static String join(String path, String own)
    {
        return path.isEmpty() ? own : path + " > " + shorten(own);
    }

    private static String shorten(String title)
    {
        return title.length() <= 30 ? title : title.substring(0, 30);
    }
}
