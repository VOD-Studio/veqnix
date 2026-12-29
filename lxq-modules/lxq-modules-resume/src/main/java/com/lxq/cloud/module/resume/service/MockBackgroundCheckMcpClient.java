package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Candidate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 未配置外部服务时禁止自动通过背调。
 * 真实场景替换为调用背调 MCP Server（stdio/SSE）的实现。
 */
@Slf4j
@Service
public class MockBackgroundCheckMcpClient implements McpClientService {

    @Override
    public String backgroundCheck(Candidate candidate) {
        throw new IllegalStateException("没有接入真实背调服务，需人工核验");
    }

    @Override
    public String querySchoolRank(String school) {
        if (school == null) {
            return "UNKNOWN";
        }
        if (school.contains("清华") || school.contains("北大") || school.contains("复旦")
                || school.contains("浙大") || school.contains("上交")) {
            return "TOP10";
        }
        return "NORMAL";
    }
}
