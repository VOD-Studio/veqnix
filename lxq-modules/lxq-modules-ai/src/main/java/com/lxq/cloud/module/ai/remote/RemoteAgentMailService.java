package com.lxq.cloud.module.ai.remote;

import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;

public interface RemoteAgentMailService
{
    @GetMapping("/api/mail-config/agent/{targetUserId}")
    R<Map<String, Object>> config(@PathVariable("targetUserId") Long targetUserId,
                                  @org.springframework.web.bind.annotation.RequestHeader Map<String, String> headers);

    @GetMapping("/api/mail-config/agent/overview/{targetUserId}")
    R<Map<String, Object>> overview(@PathVariable("targetUserId") Long targetUserId,
                                    @org.springframework.web.bind.annotation.RequestHeader Map<String, String> headers);

    @PutMapping("/api/mail-config/agent/{targetUserId}")
    R<Map<String, Object>> updateConfig(@PathVariable("targetUserId") Long targetUserId,
                                        @RequestBody Map<String, Object> fields,
                                        @org.springframework.web.bind.annotation.RequestHeader Map<String, String> headers);
}
