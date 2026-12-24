package com.lxq.cloud.module.resume.entity;

import jakarta.persistence.*;
import lombok.Data;

/**
 * 生成的面试题及候选人作答
 */
@Data
@Entity
@Table(name = "question")
public class Question {

    /** 编程题 */
    public static final String TYPE_CODING = "CODING";
    /** 案例分析题 */
    public static final String TYPE_CASE = "CASE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String flowId;

    @Column(nullable = false)
    private Long candidateId;

    @Column(length = 16)
    private String type;

    @Column(columnDefinition = "TEXT")
    private String content;

    @Lob
    @Column(columnDefinition = "LONGTEXT")
    private String answer;

    /** 0-100，AI 辅助批改后 HR 可手动调整 */
    private Double score;

    @Column(length = 1024)
    private String aiComment;
}
