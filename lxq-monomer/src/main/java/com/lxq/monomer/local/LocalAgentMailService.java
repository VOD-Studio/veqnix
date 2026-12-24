package com.lxq.monomer.local;

import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.lxq.cloud.module.ai.remote.RemoteAgentMailService;
import com.lxq.cloud.module.email.controller.MailConfigAgentController;
import com.lxq.cloud.module.email.dto.MailConfigRequest;
import com.lxq.common.core.domain.R;

/**
 * AI 助手-邮件配置本地实现（原 Feign RemoteAgentMailService → 直调 email 模块
 * MailConfigAgentController；MailConfigView/MailConfigView 包装 Map 经 JSON 往返转换）。
 *
 * @author lxq
 */
@Service
public class LocalAgentMailService implements RemoteAgentMailService
{
    @Autowired
    private MailConfigAgentController mailConfigAgentController;

    @Override
    public R<Map<String, Object>> config(Long targetUserId, Map<String, String> headers)
    {
        R<?> result = InnerLocalCalls.invokeAs(headers, () -> mailConfigAgentController.get(targetUserId));
        return InnerLocalCalls.convertRMap(result);
    }

    @Override
    public R<Map<String, Object>> overview(Long targetUserId, Map<String, String> headers)
    {
        return InnerLocalCalls.invokeAs(headers, () -> mailConfigAgentController.overview(targetUserId));
    }

    @Override
    public R<Map<String, Object>> updateConfig(Long targetUserId, Map<String, Object> fields, Map<String, String> headers)
    {
        MailConfigRequest request = InnerLocalCalls.convert(fields, MailConfigRequest.class);
        R<?> result = InnerLocalCalls.invokeAs(headers, () -> mailConfigAgentController.update(targetUserId, request));
        return InnerLocalCalls.convertRMap(result);
    }
}
