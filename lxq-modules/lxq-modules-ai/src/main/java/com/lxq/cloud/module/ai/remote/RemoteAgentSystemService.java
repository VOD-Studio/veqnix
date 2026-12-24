package com.lxq.cloud.module.ai.remote;

import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;

public interface RemoteAgentSystemService
{
    @GetMapping("/user/agent/profile/{targetUserId}")
    R<Map<String, Object>> profile(@PathVariable("targetUserId") Long targetUserId,
                                   @org.springframework.web.bind.annotation.RequestHeader Map<String, String> headers);

    @PutMapping("/user/agent/profile/{targetUserId}")
    R<Map<String, Object>> updateProfile(@PathVariable("targetUserId") Long targetUserId,
                                         @RequestBody Map<String, Object> fields,
                                         @org.springframework.web.bind.annotation.RequestHeader Map<String, String> headers);

    @PostMapping("/user/agent/verify-admin")
    R<Boolean> verifyAdmin(@RequestBody Map<String, String> proof,
                           @org.springframework.web.bind.annotation.RequestHeader Map<String, String> headers);
}
