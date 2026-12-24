package com.lxq.cloud.module.resume.repository;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/** 提交记录投影，列表无需加载简历原文和流程正文。 */
public interface CandidateFlowSummary {
    Long getCandidateId();

    String getName();

    String getPhone();

    String getEmail();

    String getTargetPosition();

    LocalDateTime getCreatedAt();

    String getFlowId();

    String getStatus();

    String getFinalGrade();

    Double getFinalScore();

    default Map<String, Object> toResponse() {
        Map<String, Object> row = new HashMap<>();
        row.put("candidateId", getCandidateId());
        row.put("name", getName());
        row.put("phone", getPhone());
        row.put("email", getEmail());
        row.put("targetPosition", getTargetPosition());
        row.put("createdAt", getCreatedAt());
        String flowId = getFlowId();
        if (flowId != null) {
            row.put("flowId", flowId);
            row.put("status", getStatus());
            row.put("finalGrade", getFinalGrade());
            row.put("finalScore", getFinalScore());
        }
        return row;
    }
}
