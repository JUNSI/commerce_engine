package com.deepcommerce.detection.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@Entity
@Table(name = "detection_rules", indexes = {
    @Index(name = "idx_dr_active", columnList = "active")
})
@EqualsAndHashCode(callSuper = true)
public class DetectionRule extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", length = 128)
    private String name;

    @Column(name = "condition_expr", length = 512)
    private String conditionExpr;

    @Column(name = "action", length = 16)
    private String action;

    @Column(name = "score")
    private Integer score;

    @Column(name = "priority")
    private Integer priority;

    @Column(name = "active")
    private Boolean active;
}
