package com.lxq.cloud.module.resume.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Offer 信息
 */
@Data
@Entity
@Table(name = "offer_info")
public class OfferInfo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String flowId;

    @Column(nullable = false)
    private Long candidateId;

    @Column(length = 128)
    private String position;

    @Column(length = 64)
    private String salary;

    @Column(length = 32)
    private String entryDate;

    @Column(length = 512)
    private String pdfPath;

    private Boolean emailSent;

    private LocalDateTime createdAt;

    @PrePersist
    public void prePersist() {
        this.createdAt = LocalDateTime.now();
    }
}
