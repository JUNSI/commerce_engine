package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * CRM 分群/标签定义 — 记录 CRM 侧的分群规则与 CE 侧的映射关系。
 */
@Data
@Entity
@Table(name = "crm_segments")
public class CrmSegment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "vendor", nullable = false, length = 64)
    private String vendor;

    @Column(name = "segment_id", nullable = false, length = 128)
    private String segmentId;

    @Column(name = "name", nullable = false, length = 128)
    private String name;

    @Column(name = "description", length = 512)
    private String description;

    /** segmentType: TAG, SEGMENT, LIST, GROUP */
    @Column(name = "segment_type", length = 32)
    private String segmentType;

    @Column(name = "criteria", length = 2000)
    private String criteria;

    @Column(name = "member_count")
    private Integer memberCount;

    @Column(name = "active")
    private Boolean active;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
