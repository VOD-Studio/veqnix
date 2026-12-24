package com.lxq.cloud.module.ai.remote;

import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

public interface RemoteAgentResumeService
{
    @GetMapping("/api/candidates/agent/{targetUserId}")
    R<List<Map<String, Object>>> resumes(@PathVariable("targetUserId") Long targetUserId,
                                         @RequestParam("email") String email,
                                         @org.springframework.web.bind.annotation.RequestHeader Map<String, String> headers);

    @PutMapping("/api/candidates/agent/{targetUserId}/{candidateId}")
    R<Map<String, Object>> updateResume(@PathVariable("targetUserId") Long targetUserId,
                                        @PathVariable("candidateId") Long candidateId,
                                        @RequestParam("email") String email,
                                        @RequestBody Map<String, Object> fields,
                                        @org.springframework.web.bind.annotation.RequestHeader Map<String, String> headers);
}
