package com.lxq.cloud.module.resume.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 招聘岗位：求职者下拉框数据源，同时驱动硬性初筛（必需技能/最低年限）与 Offer 薪资
 */
@Data
@Entity
@Table(name = "job_position")
public class JobPosition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 岗位名称（唯一） */
    @Column(nullable = false, unique = true, length = 128)
    private String name;

    /** 岗位类别：IT/PRODUCT/OTHER */
    @Column(length = 32)
    private String category;

    /** 岗位必需技能（逗号分隔，用于硬性初筛技能匹配） */
    @Column(length = 512)
    private String requiredSkills;

    /** 最低工作年限（覆盖全局 filter.workyears.min 规则） */
    private Integer minWorkYears;

    /** 薪资范围（如 20K-35K·13薪，用于 Offer） */
    @Column(length = 64)
    private String salaryRange;

    /** 公司名称 */
    @Column(length = 64)
    private String company;

    /** 公司人数规模，如 100-499 人 */
    @Column(length = 32)
    private String companySize;

    /** 工作城市 */
    @Column(length = 32)
    private String city;

    /** 办公方式：ONSITE 现场 / HYBRID 混合 / REMOTE 远程 */
    @Column(length = 16)
    private String workMode;

    /** 招聘人数 */
    private Integer headcount;

    /** 岗位要求（JD 描述） */
    @Column(columnDefinition = "TEXT")
    private String requirements;

    /** 是否启用（求职者下拉框只显示启用的岗位） */
    private Boolean enabled = true;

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
