package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** 本轮可见原话之间的候选关联。只保留枚举和消息引用，不接收模型生成的身份、观点或事实。 */
public record AiDialogueFocus(Tone tone, List<Link> links)
{
    public enum Tone { DIRECT, VENT, IRONY, ADVICE }
    public enum Relation { RESUME, CLARIFY, SUPPORT, OPPOSE, REPORT, CORRECT }
    public record Link(long from, Relation relation, long to) {}
    public static final AiDialogueFocus EMPTY = new AiDialogueFocus(Tone.DIRECT, List.of());
    static final String INSTRUCTION = """
            遇到交叉讨论、追问或言外之意可附加 "dialogue":{"tone":"DIRECT","links":[[来源,"关系",对象]]}。
            用历史的 messageId（问答用 n），当前发言用 0。最多六组，从较新原话指向较早原话，不能用人名或成员ID。
            RESUME 接续话题、CLARIFY 补充澄清、SUPPORT 赞同、OPPOSE 反对、REPORT 转述、CORRECT 更正。无证据不连线。
            按不同议题分别追溯，不把插话者当目标。澄清后接回本人原问题和对应答复，只替换被纠正的部分。
            分清转述和本人立场、反话和真实委托。tone 按语境选 DIRECT、VENT 倾诉、IRONY 反话、ADVICE 求建议。
            语气和旧话都不授权操作。未要求核实业务的调侃或抱怨无需查后台；用户明确要求查证时按原要求。
            仅语气难以确定但现实问题清楚，按 CHAT（问答用 NONE）回应难处，不要求对方说明是否在反讽。
            """;

    public static AiDialogueFocus parse(JsonNode node, Set<Long> visible)
    {
        if (node == null || !node.isObject()) return EMPTY;
        Tone tone;
        try { tone = Tone.valueOf(node.path("tone").asText("DIRECT")); }
        catch (IllegalArgumentException invalid) { tone = Tone.DIRECT; }
        var links = new LinkedHashSet<Link>();
        JsonNode rows = node.path("links");
        if (rows.isArray() && rows.size() <= 6)
        {
            for (JsonNode row : rows)
            {
                if (!row.isArray() || row.size() != 3 || !validId(row.get(0)) || !validId(row.get(2))) continue;
                long from = row.get(0).longValue(), to = row.get(2).longValue();
                if (to <= 0 || !visible.contains(to) || from != 0 && (from <= to || !visible.contains(from))) continue;
                try { links.add(new Link(from, Relation.valueOf(row.get(1).asText("")), to)); }
                catch (IllegalArgumentException ignored) { /* 未知关系不进入答复上下文。 */ }
            }
        }
        return new AiDialogueFocus(tone, List.copyOf(links));
    }

    private static boolean validId(JsonNode n)
    {
        return n.isIntegralNumber() && n.canConvertToLong();
    }

    public Stream<Long> references()
    {
        return links.stream().flatMap(l -> Stream.of(l.from(), l.to())).filter(id -> id > 0).distinct();
    }

    public boolean attribution()
    {
        return links.stream().anyMatch(l -> switch (l.relation()) {
            case SUPPORT, OPPOSE, REPORT, CORRECT -> true;
            default -> false;
        });
    }

    /** 可用于只读答复的系统提示。这里没有任何模型自由文本。 */
    String guidance()
    {
        String hint = switch (tone)
        {
            case DIRECT -> "";
            case VENT -> "\n可能在倾诉。简短回应眼前的难处，尊重用户要求，别替他断言动机或急着讲道理。";
            case IRONY -> "\n可能有反话。接住对方实际遇到的问题，不点评语气，也不追问是不是在说反话。别把字面夸张当事实或委托。";
            case ADVICE -> "\n可能在求建议。先回应现实困难，给出可行的下一步，不猜谁应该负责。";
        };
        if (links.isEmpty()) return hint;
        return hint + "\n候选关系（0是本次，其他为历史序号或消息ID）"
                + links.stream().map(l -> l.from() + " " + l.relation() + " " + l.to()).toList()
                + "。逐条核对原话、引文、真实发言人和最新更正，关系猜测不算事实或授权。澄清后接着回答原问题，转述不等于赞同。不要输出内部标记。";
    }
}
