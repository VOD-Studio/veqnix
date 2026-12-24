package com.lxq.cloud.module.ai.util;

/**
 * 深度思考内容流式拆分器：把模型输出中的 &lt;think&gt;...&lt;/think&gt; 块与正式回答实时分离。
 * 两类思考型模型输出的处理分工：
 *   1) 独立字段型（响应 delta 带 reasoning_content，如 DeepSeek-reasoner/Kimi 思考型）——
 *      spring-ai 已解析进 AssistantMessage.metadata["reasoningContent"]，调用方直接读取，不经过本类；
 *   2) 内联标签型（content 里夹带 &lt;think&gt; 块）——由本类剥离。
 *      不剥离时前端 markdown 渲染会吞掉标签本身、留下思考文字，与正式回答混在一个气泡里。
 * 流式分片可能在标签中间切开（如 "&lt;thi" + "nk&gt;"），用 carry 缓冲未决尾部，保证不吐半个标签。
 * 线程模型：每个 SSE 会话一个实例，仅在编排线程内使用，不做同步。
 *
 * @author lxq
 */
public class ThinkStreamFilter
{
    private static final String OPEN = "<think>";
    private static final String CLOSE = "</think>";

    /** 未决缓冲：暂存可能是半个标签的尾部（或 think 未闭合时的残余） */
    private final StringBuilder carry = new StringBuilder();

    /** 当前是否处于 think 块内 */
    private boolean inThink;

    /** 闭合标签刚消费完：吃掉其后紧跟的一个换行（可能在下一片才到），那是排版本能不属于回答 */
    private boolean eatNewline;

    /** 本轮是否见过 think 块（判断模型是否携带了思考内容） */
    private boolean thinkSeen;

    public boolean isThinkSeen()
    {
        return thinkSeen;
    }

    /** 拆分结果：reasoning=思考片段，content=正式回答片段（均可能为空串） */
    public record Piece(String reasoning, String content)
    {
        public boolean isEmpty()
        {
            return reasoning.isEmpty() && content.isEmpty();
        }
    }

    /** 喂入一个流式分片，返回本分片拆出的思考/正文（受 carry 影响可能比输入少至多 7 个字符，end() 时补齐） */
    public Piece feed(String chunk)
    {
        if (chunk == null || chunk.isEmpty())
        {
            return new Piece("", "");
        }
        carry.append(chunk);
        StringBuilder reasoning = new StringBuilder();
        StringBuilder content = new StringBuilder();
        while (carry.length() > 0)
        {
            // think 闭合后的首个换行跨片到达时在此吃掉（"\r" 单独悬尾则等下一片）
            if (!inThink && eatNewline)
            {
                if (carry.charAt(0) == '\n')
                {
                    carry.deleteCharAt(0);
                }
                else if (carry.charAt(0) == '\r' && carry.length() == 1)
                {
                    break;
                }
                else if (carry.charAt(0) == '\r' && carry.charAt(1) == '\n')
                {
                    carry.delete(0, 2);
                }
                eatNewline = false;
                if (carry.length() == 0)
                {
                    break;
                }
            }
            String tag = inThink ? CLOSE : OPEN;
            int idx = carry.indexOf(tag);
            if (idx >= 0)
            {
                (inThink ? reasoning : content).append(carry, 0, idx);
                carry.delete(0, idx + tag.length());
                inThink = !inThink;
                thinkSeen = true;
                eatNewline = !inThink;
                continue;
            }
            // 没见到完整标签：末尾可能挂着半个标签（如 "<thi"），留住不吐，其余放行
            int hold = partialTagSuffix(carry, tag);
            int flushTo = carry.length() - hold;
            (inThink ? reasoning : content).append(carry, 0, flushTo);
            carry.delete(0, flushTo);
            break;
        }
        return new Piece(reasoning.toString(), content.toString());
    }

    /** 流结束时冲刷未决缓冲（模型只吐出半个标签、或 think 块始终未闭合的兜底） */
    public Piece end()
    {
        if (carry.length() == 0)
        {
            return new Piece("", "");
        }
        String rest = carry.toString();
        carry.setLength(0);
        // think 未闭合时残余全归思考侧；内容侧的半个开标签原样交还（markdown 渲染会剥离未知标签）
        return inThink ? new Piece(rest, "") : new Piece("", rest);
    }

    /** carry 末尾最长多少个字符可视为 tag 的前缀（不算尾字符 "&gt;"——分片可能恰好切在 "&gt;" 之前） */
    private static int partialTagSuffix(StringBuilder sb, String tag)
    {
        String head = tag.substring(0, tag.length() - 1);
        int max = Math.min(sb.length(), head.length());
        for (int len = max; len > 0; len--)
        {
            if (sb.substring(sb.length() - len).equals(head.substring(0, len)))
            {
                return len;
            }
        }
        return 0;
    }

    /**
     * 一次性剥离（非流式场景：阶段A工具结果注入上下文前、/chat/inner 内部直调返回值），
     * 返回 [思考内容, 正式正文]。正文会 strip 掉首尾空白（剥离标签块后残留的换行）。
     */
    public static String[] strip(String text)
    {
        if (text == null || text.isEmpty())
        {
            return new String[]{"", text == null ? "" : text};
        }
        ThinkStreamFilter filter = new ThinkStreamFilter();
        Piece piece = filter.feed(text);
        Piece tail = filter.end();
        return new String[]{
                piece.reasoning() + tail.reasoning(),
                (piece.content() + tail.content()).strip()
        };
    }
}
