package com.lxq.monomer.local;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.lxq.cloud.module.ai.remote.RemoteAgentResumeService;
import com.lxq.cloud.module.resume.controller.ResumeAgentController;
import com.lxq.common.core.domain.R;

/**
 * AI 助手-简历本地实现（原 Feign RemoteAgentResumeService → 直调 resume 模块 ResumeAgentController）。
 *
 * @author lxq
 */
@Service
public class LocalAgentResumeService implements RemoteAgentResumeService
{
    @Autowired
    private ResumeAgentController resumeAgentController;

    @Override
    public R<List<Map<String, Object>>> resumes(Long targetUserId, String email, Map<String, String> headers)
    {
        return InnerLocalCalls.invokeAs(headers, () -> resumeAgentController.list(targetUserId, email));
    }

    @Override
    public R<Map<String, Object>> updateResume(Long targetUserId, Long candidateId, String email,
            Map<String, Object> fields, Map<String, String> headers)
    {
        return InnerLocalCalls.invokeAs(headers, () -> resumeAgentController.update(targetUserId, candidateId, email, fields));
    }
}
