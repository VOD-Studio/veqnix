package com.lxq.cloud.module.resume.graph;

/**
 * Graph OverAllState 中传递的 key 常量
 */
public final class FlowKeys {

    private FlowKeys() {
    }

    /** 流程实例 ID（= threadId） */
    public static final String FLOW_ID = "flowId";
    /** 候选人 ID */
    public static final String CANDIDATE_ID = "candidateId";
    /** 简历原文 */
    public static final String RESUME_TEXT = "resumeText";
    /** 候选人结构化画像（Map） */
    public static final String PROFILE = "profile";
    /** 初筛是否通过 */
    public static final String FILTER_PASSED = "filterPassed";
    /** 淘汰原因 */
    public static final String REJECT_REASON = "rejectReason";
    /** 深度评估匹配度 0-100 */
    public static final String MATCH_SCORE = "matchScore";
    /** 简历薄弱点 */
    public static final String WEAK_POINTS = "weakPoints";
    /** 岗位线 */
    public static final String JOB_LINE = "jobLine";
    /** 五维评分 Map<dimension, score> */
    public static final String SCORES = "scores";
    /** 综合评分 0-100 */
    public static final String TOTAL_SCORE = "totalScore";
    /** 笔试分数 0-100 */
    public static final String EXAM_SCORE = "examScore";
    /** 最终面试总分 */
    public static final String FINAL_SCORE = "finalScore";
    /** 等级 S/A/B/C/D */
    public static final String GRADE = "grade";
    /** 是否通过（等级判定） */
    public static final String DECISION_PASSED = "decisionPassed";
    /** 背调结果 */
    public static final String BG_RESULT = "bgResult";
    /** Offer PDF 路径 */
    public static final String OFFER_PATH = "offerPath";
    /** 人工确认标记（HITL：笔试作答恢复） */
    public static final String HUMAN_CONFIRMED = "humanConfirmed";
    /** 提取信息与表单填写是否不一致 */
    public static final String EXTRACT_MISMATCH = "extractMismatch";
    /** 人工确认标记（HITL：信息确认恢复） */
    public static final String EXTRACT_CONFIRMED = "extractConfirmed";
    /** 节点输出日志（AppendStrategy 追加） */
    public static final String LOGS = "logs";

    /** 节点结果约定：返回 Map 中该 key=false 表示节点完成但“不通过”（看板显示红色） */
    public static final String NODE_PASSED = "_nodePassed";
    /** 节点详细输出（写入 FlowNodeRecord.detail） */
    public static final String NODE_DETAIL = "_nodeDetail";
}
