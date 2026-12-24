package com.lxq.cloud.module.ai.service;

import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.mapper.AiGenerationJobMapper;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 会话及其待确认 Agent 操作的事务协调服务。 */
@Service
@RequiredArgsConstructor
public class AiConversationService
{
    private final AiSessionService sessionService;
    private final AiAgentActionService actionService;
    private final AiGenerationJobMapper generations;

    @Transactional(value = "aiTransactionManager", rollbackFor = Exception.class)
    public void delete(Long userId, Long sessionId)
    {
        AiSession session = sessionService.getOwnedForUpdate(userId, sessionId);
        if (generations.countActive(sessionId) > 0)
        {
            throw new ServiceException("请停止生成或等待完成后再删除会话");
        }
        actionService.cancelPendingForSession(userId, sessionId, "SESSION_DELETE");
        sessionService.hideFromOwner(session);
    }
}
