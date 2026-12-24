package com.lxq.cloud.module.resume.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 流程节点执行记录：状态、耗时、详细输出
 */
@Data
@Entity
@Table(name = "flow_node_record")
public class FlowNodeRecord {

    /** 待执行（灰） */
    public static final String PENDING = "PENDING";
    /** 进行中（蓝） */
    public static final String RUNNING = "RUNNING";
    /** 已完成并通过（绿） */
    public static final String PASSED = "PASSED";
    /** 已完成但不通过（红） */
    public static final String FAILED = "FAILED";
    /** 人工介入等待（紫） */
    public static final String WAITING_HUMAN = "WAITING_HUMAN";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String flowId;

    @Column(nullable = false, length = 64)
    private String nodeKey;

    @Column(length = 128)
    private String nodeName;

    @Column(length = 16)
    private String status = PENDING;

    /** 节点详细输出（提取字段 / 评分详情 / 面试题文本等） */
    @Lob
    @Column(columnDefinition = "LONGTEXT")
    private String detail;

    private LocalDateTime startedAt;

    private LocalDateTime endedAt;

    private Long durationMs;

    public FlowNodeRecord() {
    }

    public FlowNodeRecord(String flowId, String nodeKey, String nodeName) {
        this.flowId = flowId;
        this.nodeKey = nodeKey;
        this.nodeName = nodeName;
        this.status = PENDING;
    }
}
