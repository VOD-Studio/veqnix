package com.lxq.monomer.local;

import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.lxq.cloud.module.ai.remote.RemoteAgentSystemService;
import com.lxq.common.core.domain.R;
import com.lxq.system.controller.SysAgentProfileController;

/**
 * AI 助手-用户资料本地实现（原 Feign RemoteAgentSystemService → 直调 system 模块
 * SysAgentProfileController；ai 模块的 PortalScopedDataService / AiAgentActionService 消费）。
 *
 * @author lxq
 */
@Service
public class LocalAgentSystemService implements RemoteAgentSystemService
{
    @Autowired
    private SysAgentProfileController sysAgentProfileController;

    @Override
    public R<Map<String, Object>> profile(Long targetUserId, Map<String, String> headers)
    {
        return InnerLocalCalls.invokeAs(headers, () -> sysAgentProfileController.profile(targetUserId));
    }

    @Override
    public R<Map<String, Object>> updateProfile(Long targetUserId, Map<String, Object> fields, Map<String, String> headers)
    {
        return InnerLocalCalls.invokeAs(headers, () -> sysAgentProfileController.update(targetUserId, fields));
    }

    @Override
    public R<Boolean> verifyAdmin(Map<String, String> proof, Map<String, String> headers)
    {
        return InnerLocalCalls.invokeAs(headers, () -> sysAgentProfileController.verifyAdmin(proof));
    }
}
