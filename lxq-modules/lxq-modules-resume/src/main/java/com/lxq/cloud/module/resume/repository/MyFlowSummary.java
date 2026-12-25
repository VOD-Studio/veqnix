package com.lxq.cloud.module.resume.repository;

import java.time.LocalDateTime;

/** 本人的一次投递，不含联系方式和简历正文。 */
public interface MyFlowSummary {
    String getFlowId();

    Long getCandidateId();

    String getTargetPosition();

    String getStatus();

    /** 正在进行或等待本人处理的节点，流程结束后为空。 */
    String getCurrentNode();

    String getFinalGrade();

    LocalDateTime getCreatedAt();

    LocalDateTime getUpdatedAt();
}
