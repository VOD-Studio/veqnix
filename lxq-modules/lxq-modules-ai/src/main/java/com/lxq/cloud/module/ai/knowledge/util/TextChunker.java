package com.lxq.cloud.module.ai.knowledge.util;

import com.lxq.cloud.module.ai.knowledge.util.ChunkKit.Piece;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「段落合并」策略（纯函数，无 Spring 依赖）——默认策略，也是早期版本唯一的分片方式。
 *
 * <p>规则：
 * <ul>
 *   <li>按段落（空行）聚合到正文目标长度（{@link ChunkOptions#bodyMax()}）：当前块还能放下下一段就继续合并，放不下就收口；</li>
 *   <li>Markdown 按标题层级维护"文档标题 &gt; 章节"路径，作为【前缀】写进每个块——标题里的词因此既能进全文索引也能进向量；</li>
 *   <li>表格不从中间切断：整表放得下就整块保留，超长表格按行切并在每一块重复表头；</li>
 *   <li>超长段落优先在句末标点处切，其次换行，最后才硬切；</li>
 *   <li>相邻块（非表格）带重叠，缓解语义被切断；前缀、重叠的装配统一由 {@link ChunkKit#assemble} 完成，
 *       保证整块 ≤ 分片长度。</li>
 * </ul>
 *
 * @author lxq
 */
public final class TextChunker
{
    /** 整块字数硬上限（= 分片长度可配置的最大值，也是 AI 助手工具单片段的展示上限） */
    public static final int HARD_MAX = ChunkOptions.MAX_SIZE;

    public static final int MAX_CHUNKS = ChunkKit.MAX_CHUNKS;

    /** 构造章节路径时的长度上限（装配时再按分片长度的预算取末尾） */
    private static final int PATH_BUILD_MAX = 100;

    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.+?)\\s*#*\\s*$");

    private static final Pattern TABLE_SEPARATOR = Pattern.compile("^\\|?[\\s:\\-|]+\\|?$");

    private TextChunker()
    {
    }

    private enum Kind
    {
        PARA, TABLE
    }

    private record Block(String path, String body, Kind kind)
    {
    }

    /** 默认参数（段落合并 / 800 / 重叠 80 / 带前缀）分片，返回最终入库内容 */
    public static List<String> chunk(String docTitle, String rawText, boolean markdown)
    {
        ChunkOptions options = ChunkOptions.defaults(ChunkStrategy.PARAGRAPH);
        return ChunkKit.assemble(pieces(docTitle, rawText, markdown, options), options);
    }

    /**
     * 切成 Piece（尚未加前缀与重叠）。
     *
     * @param docTitle 文档标题（作为路径根）
     * @param rawText  抽取出的全文（内部会规整）
     * @param markdown 是否按 Markdown 解析标题/表格/代码块（.md 文件）
     */
    public static List<Piece> pieces(String docTitle, String rawText, boolean markdown, ChunkOptions options)
    {
        String text = ChunkKit.normalize(rawText);
        if (text.isBlank())
        {
            return List.of();
        }
        return new Engine(options).run(docTitle == null ? "" : docTitle.strip(), text, markdown);
    }

    /** 带参数的一次切分（目标长度由 options 决定，所以方法都是实例方法） */
    private static final class Engine
    {
        private final int targetMax;

        private final int targetMin;

        Engine(ChunkOptions options)
        {
            this.targetMax = options.bodyMax();
            this.targetMin = Math.max(ChunkOptions.MIN_BODY / 2, targetMax * 2 / 3);
        }

        List<Piece> run(String root, String text, boolean markdown)
        {
            List<Block> blocks = markdown ? parseMarkdown(text, root) : parsePlain(text, root);
            return pack(blocks);
        }

        // ------------------------------------------------------------ 解析

        private List<Block> parsePlain(String text, String root)
        {
            List<Block> blocks = new ArrayList<>();
            for (String paragraph : text.split("\n{2,}"))
            {
                String body = paragraph.strip();
                if (!body.isEmpty())
                {
                    addSplit(blocks, root, body, Kind.PARA);
                }
            }
            return blocks;
        }

        private List<Block> parseMarkdown(String text, String root)
        {
            List<Block> blocks = new ArrayList<>();
            String[] stack = new String[7];
            StringBuilder current = new StringBuilder();
            Kind currentKind = Kind.PARA;
            boolean inFence = false;
            for (String line : text.split("\n", -1))
            {
                String trimmed = line.strip();
                if (trimmed.startsWith("```"))
                {
                    if (!inFence)
                    {
                        flush(blocks, root, stack, current, currentKind);
                        currentKind = Kind.PARA;
                    }
                    inFence = !inFence;
                    current.append(line).append('\n');
                    if (!inFence)
                    {
                        flush(blocks, root, stack, current, currentKind);
                    }
                    continue;
                }
                if (inFence)
                {
                    current.append(line).append('\n');
                    continue;
                }
                Matcher heading = HEADING.matcher(trimmed);
                if (heading.matches())
                {
                    flush(blocks, root, stack, current, currentKind);
                    currentKind = Kind.PARA;
                    int level = heading.group(1).length();
                    // 标题行自身的路径只含它的上级：块前缀 + 正文里的标题行拼起来恰好是完整路径，不重复
                    addSplit(blocks, pathOf(root, stack), trimmed, Kind.PARA);
                    stack[level] = heading.group(2).strip();
                    for (int deeper = level + 1; deeper < stack.length; deeper++)
                    {
                        stack[deeper] = null;
                    }
                    continue;
                }
                if (trimmed.isEmpty())
                {
                    flush(blocks, root, stack, current, currentKind);
                    currentKind = Kind.PARA;
                    continue;
                }
                boolean tableLine = trimmed.startsWith("|");
                Kind lineKind = tableLine ? Kind.TABLE : Kind.PARA;
                if (current.length() > 0 && lineKind != currentKind)
                {
                    flush(blocks, root, stack, current, currentKind);
                }
                currentKind = lineKind;
                current.append(line).append('\n');
            }
            flush(blocks, root, stack, current, currentKind);
            return blocks;
        }

        private void flush(List<Block> blocks, String root, String[] stack, StringBuilder current, Kind kind)
        {
            String body = current.toString().strip();
            current.setLength(0);
            if (!body.isEmpty())
            {
                addSplit(blocks, pathOf(root, stack), body, kind);
            }
        }

        private String pathOf(String root, String[] stack)
        {
            List<String> parts = new ArrayList<>();
            if (!root.isEmpty())
            {
                parts.add(root);
            }
            for (String title : stack)
            {
                // 一级标题与文档标题相同是常态，不重复
                if (title != null && !title.isEmpty() && !title.equals(root))
                {
                    parts.add(title);
                }
            }
            return ChunkKit.trimPath(String.join(" > ", parts), PATH_BUILD_MAX);
        }

        /** 超长块在入列前就切好，保证进入打包阶段的每个块都不超过 targetMax */
        private void addSplit(List<Block> blocks, String path, String body, Kind kind)
        {
            if (body.length() <= targetMax)
            {
                blocks.add(new Block(path, body, kind));
                return;
            }
            if (kind == Kind.TABLE)
            {
                for (String part : splitTable(body))
                {
                    blocks.add(new Block(path, part, Kind.TABLE));
                }
                return;
            }
            for (String part : ChunkKit.splitText(body, targetMax))
            {
                blocks.add(new Block(path, part, Kind.PARA));
            }
        }

        // ------------------------------------------------------------ 表格

        /** 表格按行切，每块重复表头（表头 = 首行；第二行是 |---| 分隔行则一并带上） */
        List<String> splitTable(String table)
        {
            String[] lines = table.split("\n");
            int headerLines = lines.length >= 2 && TABLE_SEPARATOR.matcher(lines[1].strip()).matches() ? 2 : 1;
            StringBuilder header = new StringBuilder();
            for (int i = 0; i < headerLines; i++)
            {
                header.append(lines[i]).append('\n');
            }
            List<String> parts = new ArrayList<>();
            StringBuilder current = new StringBuilder(header);
            boolean hasRow = false;
            for (int i = headerLines; i < lines.length; i++)
            {
                String row = lines[i];
                // 单行超长（极少见）：硬切成多行，每段仍带表头
                while (header.length() + row.length() + 1 > targetMax)
                {
                    if (hasRow)
                    {
                        parts.add(current.toString().strip());
                        current = new StringBuilder(header);
                        hasRow = false;
                    }
                    int room = Math.max(40, targetMax - header.length() - 1);
                    parts.add((header + row.substring(0, Math.min(room, row.length()))).strip());
                    row = row.length() > room ? row.substring(room) : "";
                }
                if (row.isEmpty())
                {
                    continue;
                }
                if (hasRow && current.length() + row.length() + 1 > targetMax)
                {
                    parts.add(current.toString().strip());
                    current = new StringBuilder(header);
                }
                current.append(row).append('\n');
                hasRow = true;
            }
            if (hasRow)
            {
                parts.add(current.toString().strip());
            }
            return parts.isEmpty() ? List.of(table.strip()) : parts;
        }

        // ------------------------------------------------------------ 打包

        private List<Piece> pack(List<Block> blocks)
        {
            List<Piece> pieces = new ArrayList<>();
            StringBuilder current = new StringBuilder();
            String currentPath = "";
            boolean currentTable = false;
            for (Block block : blocks)
            {
                if (current.length() == 0)
                {
                    current.append(block.body());
                    currentPath = block.path();
                    currentTable = block.kind() == Kind.TABLE;
                    continue;
                }
                boolean fits = current.length() + 2 + block.body().length() <= targetMax;
                // 换章节时当前块已有一定体量就先收口，让章节边界尽量落在块边界上；
                // 块还很小就继续合并（否则几十个只有一两句话的小节会变成几十个碎块）
                boolean sectionBreak = !block.path().equals(currentPath) && current.length() >= targetMin / 2;
                if (fits && !sectionBreak)
                {
                    current.append("\n\n").append(block.body());
                    currentTable = currentTable && block.kind() == Kind.TABLE;
                }
                else
                {
                    pieces.add(new Piece(currentPath, current.toString(), currentTable));
                    current.setLength(0);
                    current.append(block.body());
                    currentPath = block.path();
                    currentTable = block.kind() == Kind.TABLE;
                }
            }
            if (current.length() > 0)
            {
                pieces.add(new Piece(currentPath, current.toString(), currentTable));
            }
            return pieces;
        }
    }
}
