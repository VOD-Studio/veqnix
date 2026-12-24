package com.lxq.cloud.module.ai.knowledge.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 一次分片用的全部参数（已校验）。
 *
 * <p>"分片长度"指<b>最终入库内容</b>（含【标题前缀】与块间重叠）的字数上限，范围 200~800——800 是 AI 助手工具单片段的展示上限，
 * 超过会被截断，所以不允许更大。算法用的是扣掉前缀与重叠预算之后的正文长度 {@link #bodyMax()}。</p>
 *
 * @param strategy     分片策略
 * @param chunkSize    整块字数上限 200~800
 * @param overlap      块间重叠字数 0~200（且 ≤ 分片长度/4），仅滑窗类策略生效
 * @param prefix       是否给每块加【文档标题 &gt; 章节】前缀
 * @param headingLevel 按标题分段时，切到第几级标题（1~6），更深层并入上级
 * @param separator    自定义分隔符（已把 \n \t 转义成真实字符）
 * @author lxq
 */
public record ChunkOptions(ChunkStrategy strategy, int chunkSize, int overlap, boolean prefix,
                           int headingLevel, String separator)
{
    public static final int MIN_SIZE = 200;

    public static final int MAX_SIZE = 800;

    public static final int DEFAULT_SIZE = 800;

    public static final int DEFAULT_OVERLAP = 80;

    public static final int MAX_OVERLAP = 200;

    /** 算法可用的正文长度下限，再小的块没有检索价值 */
    public static final int MIN_BODY = 100;

    public static final int DEFAULT_HEADING_LEVEL = 2;

    public static final String DEFAULT_SEPARATOR = "---";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static ChunkOptions defaults(ChunkStrategy strategy)
    {
        return new ChunkOptions(strategy, DEFAULT_SIZE, strategy.usesOverlap() ? DEFAULT_OVERLAP : 0,
                strategy.defaultPrefix(), DEFAULT_HEADING_LEVEL, DEFAULT_SEPARATOR);
    }

    /**
     * 由用户输入构造并校验；null 的参数取该策略默认值。
     *
     * @throws IllegalArgumentException 参数不合法（消息可直接展示给用户）
     */
    public static ChunkOptions of(ChunkStrategy strategy, Integer chunkSize, Integer overlap, Boolean prefix,
                                  Integer headingLevel, String separator)
    {
        ChunkStrategy s = strategy == null ? ChunkStrategy.PARAGRAPH : strategy;
        ChunkOptions d = defaults(s);
        int size = chunkSize == null ? d.chunkSize : chunkSize;
        // 没指定重叠时取默认值，但不超过分片长度的 1/4（小分片 + 默认 80 字重叠本身就不合法）
        int lap = !s.usesOverlap() ? 0 : (overlap == null ? Math.min(d.overlap, size / 4) : overlap);
        // 强制前缀的策略（EXCEL）忽略开关，其余按入参/默认值
        boolean pre = s.forcesPrefix() || (prefix == null ? d.prefix : prefix);
        int level = headingLevel == null ? d.headingLevel : headingLevel;
        String sep = separator == null ? d.separator : unescape(separator);

        if (size < MIN_SIZE || size > MAX_SIZE)
        {
            throw new IllegalArgumentException("分片长度须在 " + MIN_SIZE + " ~ " + MAX_SIZE + " 字之间（800 是 AI 助手单片段的展示上限）");
        }
        if (lap < 0 || lap > MAX_OVERLAP || lap > size / 4)
        {
            throw new IllegalArgumentException("重叠字数须在 0 ~ " + Math.min(MAX_OVERLAP, size / 4) + " 之间（不超过分片长度的四分之一）");
        }
        if (level < 1 || level > 6)
        {
            throw new IllegalArgumentException("标题层级须在 1 ~ 6 之间");
        }
        if (s.usesSeparator() && (sep == null || sep.isEmpty()))
        {
            throw new IllegalArgumentException("请填写分隔符");
        }
        if (sep != null && sep.length() > 50)
        {
            throw new IllegalArgumentException("分隔符不超过 50 个字符");
        }
        ChunkOptions options = new ChunkOptions(s, size, lap, pre, level, sep);
        if (options.bodyMax() < MIN_BODY)
        {
            throw new IllegalArgumentException("分片长度太小：扣除标题前缀与重叠后正文只剩 " + options.bodyMax()
                    + " 字（至少 " + MIN_BODY + "）。请调大分片长度，或减小重叠 / 关闭标题前缀");
        }
        return options;
    }

    /** 标题路径前缀的字数预算（不开前缀为 0） */
    public int pathMax()
    {
        return prefix ? Math.min(100, chunkSize / 5) : 0;
    }

    /** 实际生效的重叠（不支持重叠的策略恒为 0） */
    public int effectiveOverlap()
    {
        return strategy.usesOverlap() ? overlap : 0;
    }

    /** 算法可用的正文最大长度 = 分片长度 - 前缀预算（含【】与换行 3 字） - 重叠预算（含换行 1 字） */
    public int bodyMax()
    {
        int reservedPrefix = pathMax() > 0 ? pathMax() + 3 : 0;
        int reservedOverlap = effectiveOverlap() > 0 ? effectiveOverlap() + 1 : 0;
        return chunkSize - reservedPrefix - reservedOverlap;
    }

    // ---------------------------------------------------------------- 持久化（kb_document.chunk_params）

    /** 序列化成 kb_document.chunk_params 里存的 JSON（不含策略，策略单独一列） */
    public String paramsJson()
    {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("chunkSize", chunkSize);
        node.put("overlap", overlap);
        node.put("prefix", prefix);
        node.put("headingLevel", headingLevel);
        node.put("separator", separator);
        return node.toString();
    }

    /**
     * 还原库里存的配置；策略为空（早期入库的文档）或参数损坏时回落到该策略默认值，不抛异常——
     * 一个脏配置不应让整篇文档无法重建。
     */
    public static ChunkOptions fromStored(String strategyCode, String paramsJson)
    {
        ChunkStrategy s = ChunkStrategy.of(strategyCode).orElse(ChunkStrategy.PARAGRAPH);
        if (paramsJson == null || paramsJson.isBlank())
        {
            return defaults(s);
        }
        try
        {
            JsonNode node = MAPPER.readTree(paramsJson);
            return of(s,
                    node.hasNonNull("chunkSize") ? node.get("chunkSize").asInt() : null,
                    node.hasNonNull("overlap") ? node.get("overlap").asInt() : null,
                    node.hasNonNull("prefix") ? node.get("prefix").asBoolean() : null,
                    node.hasNonNull("headingLevel") ? node.get("headingLevel").asInt() : null,
                    // 已转义过的分隔符再走一次 unescape 是幂等的（真实换行不含反斜杠）
                    node.hasNonNull("separator") ? node.get("separator").asText() : null);
        }
        catch (JsonProcessingException | IllegalArgumentException e)
        {
            return defaults(s);
        }
    }

    /** 把用户键盘输入的字面 \n \t \r 转成真实字符（表单里没法直接输入换行） */
    static String unescape(String raw)
    {
        return raw.replace("\\r", "\r").replace("\\n", "\n").replace("\\t", "\t");
    }
}
