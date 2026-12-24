package com.lxq.cloud.module.ai.knowledge.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 用户问句的关键词处理（纯函数）。
 *
 * <p>MySQL ngram 分词（ngram_token_size=2）把"牛马杀怎么玩"切成 牛马/马杀/杀怎/怎么/么玩，其中"怎么""么玩""杀怎"
 * 这类疑问词与跨词碎片会命中大量无关文档块。检索前先把疑问词/语气词当分隔符切开，只在词段内部取二元组：
 * "牛马杀怎么玩" → 段 ["牛马杀", "玩"] → 二元组 {牛马, 马杀}。</p>
 *
 * @author lxq
 */
public final class QueryTerms
{
    /** 疑问词、语气词、客套话；按长度降序，保证"怎么样"先于"怎么"被整体匹配 */
    private static final String[] STOP_PHRASES = {
            "我想知道", "我想问", "可不可以", "告诉我", "有哪些", "什么样", "怎么样", "怎么办", "为什么",
            "能不能", "是什么", "请问", "帮我", "怎么", "如何", "怎样", "哪些", "什么", "为何", "是否", "一下",
            "吗", "呢", "吧", "啊", "呀", "的", "了", "是", "请", "里"
    };

    private static final Pattern STOP = Pattern.compile(String.join("|", java.util.Arrays.stream(STOP_PHRASES)
            .map(Pattern::quote).toArray(String[]::new)));

    /** 非字母数字且非 CJK 的一律当分隔符（标点、空白、符号） */
    private static final Pattern NOT_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    private QueryTerms()
    {
    }

    /** 去掉疑问词后的词段（小写、已按标点与疑问词切开） */
    public static List<String> segments(String query)
    {
        if (query == null)
        {
            return List.of();
        }
        String cleaned = STOP.matcher(query.toLowerCase(Locale.ROOT)).replaceAll(" ");
        cleaned = NOT_WORD.matcher(cleaned).replaceAll(" ").strip();
        if (cleaned.isEmpty())
        {
            return List.of();
        }
        List<String> segments = new ArrayList<>();
        for (String segment : cleaned.split("\\s+"))
        {
            if (!segment.isEmpty())
            {
                segments.add(segment);
            }
        }
        return segments;
    }

    /** 送进 FULLTEXT 的查询串：词段以空格连接；问句全是疑问词时退回原句 */
    public static String keywordQuery(String query)
    {
        List<String> segments = segments(query);
        if (segments.isEmpty())
        {
            return query == null ? "" : query.strip();
        }
        return String.join(" ", segments);
    }

    /** 门控用的二元组集合：ASCII 字母数字连续段取整词（≥2 字符），其余（CJK）取相邻两字 */
    public static Set<String> bigrams(String text)
    {
        Set<String> result = new LinkedHashSet<>();
        for (String segment : segments(text))
        {
            collect(segment, result);
        }
        return result;
    }

    /** 文档块的二元组（不去疑问词：只是拿来和问句二元组求交集） */
    public static Set<String> chunkBigrams(String content)
    {
        Set<String> result = new LinkedHashSet<>();
        if (content == null)
        {
            return result;
        }
        for (String segment : NOT_WORD.matcher(content.toLowerCase(Locale.ROOT)).replaceAll(" ").strip().split("\\s+"))
        {
            if (!segment.isEmpty())
            {
                collect(segment, result);
            }
        }
        return result;
    }

    private static void collect(String segment, Set<String> out)
    {
        int i = 0;
        int n = segment.length();
        while (i < n)
        {
            if (isAsciiWord(segment.charAt(i)))
            {
                int j = i;
                while (j < n && isAsciiWord(segment.charAt(j)))
                {
                    j++;
                }
                if (j - i >= 2)
                {
                    out.add(segment.substring(i, j));
                }
                i = j;
            }
            else
            {
                int j = i;
                while (j < n && !isAsciiWord(segment.charAt(j)))
                {
                    j++;
                }
                for (int k = i; k + 1 < j; k++)
                {
                    out.add(segment.substring(k, k + 2));
                }
                i = j;
            }
        }
    }

    private static boolean isAsciiWord(char c)
    {
        return c < 128 && Character.isLetterOrDigit(c);
    }
}
