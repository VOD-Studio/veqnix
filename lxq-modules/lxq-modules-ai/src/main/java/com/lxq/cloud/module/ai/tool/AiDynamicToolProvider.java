package com.lxq.cloud.module.ai.tool;

import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.function.Consumer;

/**
 * 全系统动态 AI 工具提供者 SPI。
 *
 * <p>由单体装配层（lxq-monomer）实现并注册为 Spring Bean，把当前登录用户在全系统权限范围内
 * 允许查看、查询和执行的业务操作（群聊/私聊/群投票/群任务/简历与分享冷却/论坛/通知/资料/管理员操作等）
 * 以严格绑定 {@code scope.userId()} 与 {@code scope.admin()} 的 ToolCallback 形式挂载到智能问数中。</p>
 */
public interface AiDynamicToolProvider
{
    List<ToolCallback> toolsFor(UserToolScope scope);

    /** 未区分读写的旧提供者仅在明确的操作轮次启用，查询轮次默认不授予工具。 */
    default List<ToolCallback> toolsFor(UserToolScope scope, boolean writeIntent)
    {
        return writeIntent ? toolsFor(scope) : List.of();
    }

    /** 未声明为只读的回调一律按可能产生业务变更处理。 */
    default boolean isReadOnly(String name)
    {
        return false;
    }

    default String promptSummary(boolean admin)
    {
        return "";
    }

    default String promptSummary(boolean admin, boolean writeIntent)
    {
        return writeIntent ? promptSummary(admin) : "";
    }

    record UserToolScope(
            Long userId,
            String username,
            boolean admin,
            Long sessionId,
            Consumer<String> progress,
            String question
    )
    {
        public UserToolScope(Long userId, String username, boolean admin, Long sessionId, Consumer<String> progress)
        {
            this(userId, username, admin, sessionId, progress, "");
        }

        public void report(String step)
        {
            if (progress != null && step != null && !step.isBlank())
            {
                progress.accept(step);
            }
        }
    }
}
