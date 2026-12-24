package com.lxq.cloud.module.resume.entity;

import jakarta.persistence.*;
import lombok.Data;

/**
 * 各维度评分记录
 */
@Data
@Entity
@Table(name = "score_record")
public class ScoreRecord {

    /** 专业技能深度 */
    public static final String DIM_SKILL = "SKILL";
    /** 沟通表达能力 */
    public static final String DIM_COMMUNICATION = "COMMUNICATION";
    /** 职业稳定性 */
    public static final String DIM_STABILITY = "STABILITY";
    /** 学历背景含金量 */
    public static final String DIM_EDUCATION = "EDUCATION";
    /** 项目复杂度与影响力 */
    public static final String DIM_PROJECT = "PROJECT";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String flowId;

    @Column(nullable = false)
    private Long candidateId;

    @Column(length = 64)
    private String dimension;

    /** 0-10 */
    private Double score;

    private Double weight;

    @Column(length = 1024)
    private String comment;
}
