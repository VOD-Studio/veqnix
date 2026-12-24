package com.lxq.cloud.module.ai.knowledge.util;

import java.util.Arrays;
import java.util.Optional;

/**
 * 分片策略目录（主流 RAG 的几种切法）。每种策略声明自己用到哪些参数，后台页据此动态渲染表单。
 *
 * <p>共同参数：分片长度（整块含标题前缀与重叠的字数上限）、标题前缀开关。
 * 其余按需：重叠（滑窗类）、标题层级（按标题）、分隔符（自定义）。</p>
 *
 * @author lxq
 */
public enum ChunkStrategy
{
    PARAGRAPH("段落合并（推荐）",
            "按段落聚合到目标长度；Markdown 识别标题层级/表格/代码块，大表按行拆开并重复表头。通用文档的首选，行为与早期版本一致。",
            true, false, false, true),

    RECURSIVE("递归字符切分",
            "类 LangChain RecursiveCharacterTextSplitter：先按空行、再换行、再句号逗号空格逐级往下切，直到每块都不超过长度。对无结构的长文本最稳。",
            true, false, false, true),

    SENTENCE("按句聚合",
            "先切成句子（。！？；换行），再把相邻整句装进一块，永远不会把一句话切成两半，适合口语化/说明性文字。",
            true, false, false, true),

    FIXED("固定长度",
            "不管语义，每 N 个字硬切一块，块与块之间有重叠。最简单、结果最可预期，但可能把句子拦腰切断。",
            true, false, false, true),

    HEADING("按标题分段",
            "一个标题（及其下内容）一块，更深层的小标题并入上一级。识别 Markdown 的 #、以及中文公文常见的「第X章」「一、」「（一）」「1.1」；过长的章节再按句子切。适合制度、手册、规范。",
            false, true, false, true),

    SEPARATOR("自定义分隔符",
            "你指定一个分隔符（如 --- 或 ###），文档按它切，每段一块，不合并不补重叠；超长的段落再按句子切。适合作者已经手工分好段的资料。",
            false, false, true, true),

    QA("问答对",
            "一问一答一块：识别以「Q:」「问：」「问题：」开头的行，或以问号结尾的 Markdown 标题。适合 FAQ。找不到问答格式会提示失败。",
            false, false, false, false),

    EXCEL("Excel 行分块（表格专用）",
            "专针对 Excel：一个工作表切成若干块，每块 =【文档标题 · 工作表名】+ 表头 + 连续若干行数据，表头在每块重复、一行数据永不拆成两半。仅适用于 xlsx / xls 文件（Excel 文件选其他策略时按表格 Markdown 走通用切法）。工作表名恒进前缀，不受标题前缀开关控制。",
            false, false, false, true)
    {
        @Override
        public boolean usesPrefixToggle()
        {
            return false;
        }

        @Override
        public boolean forcesPrefix()
        {
            return true;
        }
    };

    private final String label;

    private final String description;

    private final boolean usesOverlap;

    private final boolean usesHeadingLevel;

    private final boolean usesSeparator;

    private final boolean defaultPrefix;

    ChunkStrategy(String label, String description, boolean usesOverlap, boolean usesHeadingLevel,
                  boolean usesSeparator, boolean defaultPrefix)
    {
        this.label = label;
        this.description = description;
        this.usesOverlap = usesOverlap;
        this.usesHeadingLevel = usesHeadingLevel;
        this.usesSeparator = usesSeparator;
        this.defaultPrefix = defaultPrefix;
    }

    public String label()
    {
        return label;
    }

    public String description()
    {
        return description;
    }

    /** 是否支持块间重叠（滑窗类策略；按语义边界切的策略不加重叠） */
    public boolean usesOverlap()
    {
        return usesOverlap;
    }

    public boolean usesHeadingLevel()
    {
        return usesHeadingLevel;
    }

    public boolean usesSeparator()
    {
        return usesSeparator;
    }

    /** 默认是否给每块加【文档标题 &gt; 章节】前缀 */
    public boolean defaultPrefix()
    {
        return defaultPrefix;
    }

    /** 前缀开关对该策略是否有意义（后台表单据此决定是否显示开关） */
    public boolean usesPrefixToggle()
    {
        return true;
    }

    /** 是否强制开启标题前缀（EXCEL：工作表名必须进前缀，否则行数据失去归属，检索不可用） */
    public boolean forcesPrefix()
    {
        return false;
    }

    /** 按编码取策略；空值 / 未知编码返回空 */
    public static Optional<ChunkStrategy> of(String code)
    {
        if (code == null || code.isBlank())
        {
            return Optional.empty();
        }
        return Arrays.stream(values()).filter(s -> s.name().equalsIgnoreCase(code.trim())).findFirst();
    }
}
