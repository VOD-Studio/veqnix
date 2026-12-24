package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Candidate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 模拟背调 MCP 客户端：模拟一次外部调用耗时后返回通过。
 * 真实场景替换为调用背调 MCP Server（stdio/SSE）的实现。
 */
@Slf4j
@Service
public class MockBackgroundCheckMcpClient implements McpClientService {

    @Override
    public String backgroundCheck(Candidate candidate) {
        log.info("调用模拟背调 MCP 服务, candidate={}", candidate.getName());
        try {
            Thread.sleep(800);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return String.format("PASS - 候选人[%s]身份核验通过，无不良记录（模拟背调结果）", candidate.getName());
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
