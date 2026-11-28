package com.deepcommerce.configuration.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Entity
@Table(name = "feature_flags")
@Data
@EqualsAndHashCode(callSuper = true)
public class FeatureFlag extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String flagKey;
    private String name;
    private boolean enabled;
    private Integer grayScalePercent;
    private String whiteList;
    private String description;
}
