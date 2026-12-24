package com.lxq.cloud.module.resume.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 来访者 IP 记录：提交次数统计 + 封禁状态
 */
@Data
@Entity
@Table(name = "ip_record")
public class IpRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64, unique = true)
    private String ip;

    /** 累计提交简历次数 */
    @Column(nullable = false)
    private Integer submitCount = 0;

    private LocalDateTime firstSeenAt;

    private LocalDateTime lastSeenAt;

    /** 是否已封禁 */
    @Column(nullable = false)
    private Boolean banned = false;

    @Column(length = 255)
    private String banReason;

    private LocalDateTime bannedAt;
}
