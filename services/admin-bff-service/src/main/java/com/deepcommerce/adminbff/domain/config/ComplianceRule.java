package com.deepcommerce.adminbff.domain.config;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "compliance_rules")
public class ComplianceRule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rule_type", nullable = false, length = 64)
    private String ruleType;

    @Column(nullable = false, length = 256)
    private String name;

    @Column(name = "condition_expr", length = 1024)
    private String conditionExpr;

    @Column(length = 64)
    private String action;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "gray_scale")
    private boolean grayScale = false;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
