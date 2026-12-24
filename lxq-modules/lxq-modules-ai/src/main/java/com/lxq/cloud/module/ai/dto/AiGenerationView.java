package com.lxq.cloud.module.ai.dto;

import com.lxq.cloud.module.ai.entity.AiMessage;
import com.lxq.cloud.module.ai.entity.AiSession;
import com.lxq.cloud.module.ai.entity.AiGenerationJob;

public record AiGenerationView(String jobId, Long conversationId, String sessionName, Long userMessageId,
                               Long messageId, String clientRequestId, String status, long version,
                               String error, String actionToken, int tokenUsage, AiMessage message)
{
    public static AiGenerationView of(AiGenerationJob job, AiSession session, AiMessage message, boolean includeContent)
    {
        int tokens = message == null || message.getTokenUsage() == null ? 0 : message.getTokenUsage();
        return new AiGenerationView(job.getId().toString(), job.getSessionId(), session.getSessionName(),
                job.getUserMessageId(), job.getMessageId(), job.getClientRequestId(), job.getStatus(),
                job.getVersion(), job.getErrorMessage(), job.getActionToken(), tokens, includeContent ? message : null);
    }
}
