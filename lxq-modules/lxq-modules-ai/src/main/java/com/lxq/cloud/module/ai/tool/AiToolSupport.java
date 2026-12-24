package com.lxq.cloud.module.ai.tool;

import com.lxq.cloud.module.ai.dto.AgentActionView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;

import java.util.List;
import java.util.function.Consumer;

/**
 * AI 工具的 ToolContext 公共支撑（DatabaseQueryTool 之外的新工具共用）：
 * 身份键读取（aiChatExecutor 线程无 ThreadLocal，身份一律来自 ToolContext）、
 * 进度回调（编排方注入的 progress Consumer → SSE status 事件）、
 * 确认卡推送（编排方注入的 actionCallback Consumer → SSE action 事件）。
 *
 * @author lxq
 */
public final class AiToolSupport
{
    private static final Logger log = LoggerFactory.getLogger(AiToolSupport.class);

    private AiToolSupport()
    {
    }

    /** 读 Long 型上下文键；编排侧只放 Long/String 等明确类型，非法类型按缺失处理 */
    public static Long contextLong(ToolContext ctx, String key)
    {
        if (ctx == null)
        {
            return null;
        }
        Object v = ctx.getContext().get(key);
        return v instanceof Long ? (Long) v : (v instanceof Number ? ((Number) v).longValue() : null);
    }

    public static String contextString(ToolContext ctx, String key)
    {
        if (ctx == null)
        {
            return null;
        }
        Object v = ctx.getContext().get(key);
        return v instanceof String ? (String) v : null;
    }

    /** 读 List 型上下文键（如编排方注入的本轮附件）；类型不符按空列表处理 */
    @SuppressWarnings("unchecked")
    public static <T> List<T> contextList(ToolContext ctx, String key)
    {
        if (ctx == null)
        {
            return List.of();
        }
        Object v = ctx.getContext().get(key);
        return v instanceof List ? (List<T>) v : List.of();
    }

    /** 推送思考步骤（编排方未注入 progress 时静默跳过） */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void report(ToolContext ctx, String text)
    {
        invoke(ctx, "progress", text);
    }

    /** 推送两阶段确认卡片（编排方未注入 actionCallback 时静默跳过，卡片仍可经会话历史回放） */
    public static void pushAction(ToolContext ctx, AgentActionView view)
    {
        invoke(ctx, "actionCallback", view);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void invoke(ToolContext ctx, String key, Object payload)
    {
        if (ctx == null)
        {
            return;
        }
        Object callback = ctx.getContext().get(key);
        if (callback instanceof Consumer)
        {
            try
            {
                ((Consumer) callback).accept(payload);
            }
            catch (Exception e)
            {
                log.debug("[AI-Tool] 上下文回调失败({}): {}", key, e.getMessage());
            }
        }
    }
}
