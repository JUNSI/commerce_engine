package com.deepcommerce.adminbff.domain.config;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "feature_flags")
public class FeatureFlag {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "flag_key", nullable = false, length = 128, unique = true)
    private String flagKey;

    @Column(nullable = false, length = 256)
    private String name;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "gray_scale_percent")
    private Integer grayScalePercent;

    @Column(name = "white_list", length = 512)
    private String whiteList;

    @Column(length = 512)
    private String description;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
