package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Candidate;

/**
 * 外部 MCP 服务客户端接口（背调 / 学校排名 / 公司背景等外部依赖）。
 * 默认实现为模拟客户端；接入真实 MCP 服务时替换实现即可。
 */
public interface McpClientService {

    /**
     * 背景调查
     *
     * @param candidate 候选人
     * @return 背调结论文本（PASS / FAIL + 说明）
     */
    String backgroundCheck(Candidate candidate);

    /**
     * 查询学校排名（评分 Agent 可用）
     */
    default String querySchoolRank(String school) {
        return "UNKNOWN";
    }
}
