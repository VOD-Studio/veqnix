package com.lxq.cloud.module.resume.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 个人简历分享链接配置（支持可选访问密码与附件查看控制）
 */
@Data
@Entity
@Table(name = "resume_share")
public class ResumeShare {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "candidate_id", nullable = false, unique = true)
    private Long candidateId;

    @Column(name = "share_token", nullable = false, unique = true, length = 64)
    private String shareToken;

    @Column(nullable = false)
    private Boolean enabled = true;

    @Column(name = "password_hash", length = 120)
    private String passwordHash;

    @Column(name = "allow_attachment", nullable = false)
    private Boolean allowAttachment = true;

    @Column(name = "view_count", nullable = false)
    private Integer viewCount = 0;

    @Column(name = "failed_attempts", nullable = false)
    private Integer failedAttempts = 0;

    @Column(name = "cooldown_level", nullable = false)
    private Integer cooldownLevel = 0;

    @Column(name = "cooldown_until")
    private LocalDateTime cooldownUntil;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    public void prePersist() {
        LocalDateTime now = LocalDateTime.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        this.updatedAt = now;
        if (this.enabled == null) {
            this.enabled = true;
        }
        if (this.allowAttachment == null) {
            this.allowAttachment = true;
        }
        if (this.viewCount == null) {
            this.viewCount = 0;
        }
        if (this.failedAttempts == null) {
            this.failedAttempts = 0;
        }
        if (this.cooldownLevel == null) {
            this.cooldownLevel = 0;
        }
    }

    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
