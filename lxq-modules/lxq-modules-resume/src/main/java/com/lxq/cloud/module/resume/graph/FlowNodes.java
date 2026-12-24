package com.lxq.cloud.module.resume.graph;

import java.util.List;

/**
 * 流程节点定义（key + 中文名，按执行顺序）。前端看板、节点记录初始化均以此为准。
 */
public final class FlowNodes {

    private FlowNodes() {
    }

    public record NodeDef(String key, String name) {
    }

    public static final List<NodeDef> ALL = List.of(
            new NodeDef("extract", "简历上传与信息提取"),
            new NodeDef("confirmExtract", "信息确认（人工）"),
            new NodeDef("filter", "硬性条件初筛"),
            new NodeDef("evaluate", "深度评估（AI 匹配）"),
            new NodeDef("route", "岗位路由"),
            new NodeDef("parallelScore", "五维并行评分"),
            new NodeDef("aggregate", "评分汇总与排名"),
            new NodeDef("genQuestions", "生成个性化面试题"),
            new NodeDef("writtenExam", "笔试作答（候选人）"),
            new NodeDef("gradeExam", "笔试 AI 评分"),
            new NodeDef("decision", "面试等级判定"),
            new NodeDef("backgroundCheck", "背景调查"),
            new NodeDef("offer", "生成 Offer 并发送"),
            new NodeDef("reject", "发送淘汰通知")
    );

    /** HITL 节点 key：候选人作答 */
    public static final String HITL_NODE = "writtenExam";
    /** HITL 节点 key：提取信息与表单不一致时人工确认 */
    public static final String HITL_EXTRACT_NODE = "confirmExtract";

    public static String nameOf(String key) {
        return ALL.stream().filter(n -> n.key().equals(key)).findFirst()
                .map(NodeDef::name).orElse(key);
    }
}
