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

    default String promptSummary(boolean admin)
    {
        return "";
    }

    record UserToolScope(
            Long userId,
            String username,
            boolean admin,
            Long sessionId,
            Consumer<String> progress
    )
    {
        public void report(String step)
        {
            if (progress != null && step != null && !step.isBlank())
            {
                progress.accept(step);
            }
        }
    }
}
