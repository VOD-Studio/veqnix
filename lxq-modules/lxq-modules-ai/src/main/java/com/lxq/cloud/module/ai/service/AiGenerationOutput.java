package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.dto.AgentActionView;

/** AI 编排输出，交由服务端任务持久化或旧 SSE 接口转发。 */
public interface AiGenerationOutput
{
    void status(String text);

    void reasoning(String chunk);

    void content(String chunk);

    void action(AgentActionView view);

    /** 首次执行时绑定目标操作，重试必须沿用该目标。 */
    default void bindAction(String token)
    {
    }

    default String actionToken()
    {
        return null;
    }

    /** 没有已绑定目标时，只有首次执行可以选择待处理卡片。 */
    default boolean canSelectAction()
    {
        return true;
    }

    /** 已停止的任务不能继续编排。 */
    void checkActive();

    default void checkStreamingActive()
    {
        checkActive();
    }
}
