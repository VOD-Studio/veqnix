package com.lxq.cloud.module.resume.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 流程实例，flowId 同时作为 Graph 的 threadId（用于 HITL 断点续传）
 */
@Data
@Entity
@Table(name = "flow_instance")
public class FlowInstance {

    /** 运行中 */
    public static final String STATUS_RUNNING = "RUNNING";
    /** 等待人工介入（HITL） */
    public static final String STATUS_WAITING_HUMAN = "WAITING_HUMAN";
    /** 已通过并发 Offer */
    public static final String STATUS_FINISHED_PASSED = "FINISHED_PASSED";
    /** 已淘汰 */
    public static final String STATUS_FINISHED_REJECTED = "FINISHED_REJECTED";
    /** 流程异常 */
    public static final String STATUS_FAILED = "FAILED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String flowId;

    @Column(nullable = false)
    private Long candidateId;

    @Column(length = 64)
    private String currentNode;

    @Column(length = 32)
    private String status;

    @Column(length = 4)
    private String finalGrade;

    private Double finalScore;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @PrePersist
    public void prePersist() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
