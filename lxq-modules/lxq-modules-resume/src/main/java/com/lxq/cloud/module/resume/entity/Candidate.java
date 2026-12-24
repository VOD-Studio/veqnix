package com.lxq.cloud.module.resume.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 候选人（基本信息 + AI 提取字段）
 */
@Data
@Entity
@Table(name = "candidate")
public class Candidate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 关联的门户账号；历史/匿名投递可为空，读取时再以唯一邮箱兜底归属。 */
    @Column(name = "owner_user_id")
    private Long ownerUserId;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(nullable = false, length = 32)
    private String phone;

    @Column(nullable = false, length = 128)
    private String email;

    @Column(length = 8)
    private String gender;

    private Integer age;

    @Column(length = 128)
    private String school;

    /** 学历：博士/硕士/本科/大专/其他 */
    @Column(length = 32)
    private String education;

    /** 是否全日制 */
    private Boolean fullTime;

    @Column(length = 2048)
    private String techStack;

    @Column(length = 128)
    private String targetPosition;

    /** 提交简历时的客户端 IP */
    @Column(length = 64)
    private String ip;

    /** 岗位类别：IT / PRODUCT / OTHER */
    @Column(length = 32)
    private String positionCategory;

    private Integer workYears;

    /** 是否双一流院校 */
    private Boolean doubleFirstClass;

    @Column(columnDefinition = "TEXT")
    private String workExperience;

    @Column(columnDefinition = "TEXT")
    private String projectExperience;

    /** 简历原文 */
    @Lob
    @Column(columnDefinition = "LONGTEXT")
    private String rawText;

    /** PENDING / SUCCESS / FAILED(待人工补录) */
    @Column(length = 16)
    private String extractStatus = "PENDING";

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
