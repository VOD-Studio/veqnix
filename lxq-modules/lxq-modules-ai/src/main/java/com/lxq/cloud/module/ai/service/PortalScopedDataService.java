package com.lxq.cloud.module.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.ai.remote.RemoteAgentMailService;
import com.lxq.cloud.module.ai.remote.RemoteAgentResumeService;
import com.lxq.cloud.module.ai.remote.RemoteAgentSystemService;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 普通用户 AI 查询的数据闸门。
 *
 * <p>不接收 SQL，也不让模型选择目标用户；所有远端请求固定使用当前登录 userId。
 * 2026-09-09 起由一次性快照注入改为按需单查（getMyPersonalData 工具逐类调用）。</p>
 */
@Service
@RequiredArgsConstructor
public class PortalScopedDataService
{
    private final RemoteAgentSystemService systemService;
    private final RemoteAgentMailService mailService;
    private final RemoteAgentResumeService resumeService;
    private final AiUserStatService aiUserStatService;
    private final ObjectMapper objectMapper;

    /** 本人资料（昵称/手机/部门等） */
    public Map<String, Object> myProfile(Long userId, String username)
    {
        return require(systemService.profile(userId, internalHeaders(userId, username)));
    }

    /** 本人邮件配置与订阅概览 */
    public Map<String, Object> myMail(Long userId, String username)
    {
        return require(mailService.overview(userId, internalHeaders(userId, username)));
    }

    /** 本人简历列表（账号归属，以及已验证邮箱关联的历史简历） */
    public List<Map<String, Object>> myResumes(Long userId, String username)
    {
        Map<String, Object> profile = myProfile(userId, username);
        String email = Boolean.TRUE.equals(profile.get("emailVerified")) ? Objects.toString(profile.get("email"), "") : "";
        return require(resumeService.resumes(userId, email, internalHeaders(userId, username)));
    }

    /** 本人最近 7 天 AI 使用逐日统计（会话/提问/回答/token） */
    public List<Map<String, Object>> myAiUsage(Long userId)
    {
        return aiUserStatService.sevenDayDetail(userId);
    }

    /** 单项数据 JSON 序列化（工具返回文本用） */
    public String toJson(Object data)
    {
        try
        {
            return objectMapper.writeValueAsString(data);
        }
        catch (Exception e)
        {
            throw new ServiceException("无法构建安全数据上下文");
        }
    }

    private <T> T require(R<T> result)
    {
        if (result == null || R.isError(result) || result.getData() == null)
            throw new ServiceException(result == null || result.getMsg() == null ? "业务数据服务暂不可用" : result.getMsg());
        return result.getData();
    }

    private Map<String, String> internalHeaders(Long userId, String username)
    {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(SecurityConstants.FROM_SOURCE, SecurityConstants.INNER);
        headers.put(SecurityConstants.DETAILS_USER_ID, String.valueOf(userId));
        headers.put(SecurityConstants.DETAILS_USERNAME,
                username == null || username.isBlank() ? "portal-user" : username);
        return headers;
    }
}
