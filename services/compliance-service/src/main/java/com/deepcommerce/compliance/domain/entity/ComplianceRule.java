package com.deepcommerce.compliance.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@Entity
@Table(name = "compliance_rules", indexes = {
    @Index(name = "idx_rule_code", columnList = "rule_code"),
    @Index(name = "idx_rule_type", columnList = "rule_type"),
    @Index(name = "idx_rule_active", columnList = "active")
})
@EqualsAndHashCode(callSuper = true)
public class ComplianceRule extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rule_code", nullable = false, unique = true, length = 32)
    private String ruleCode;

    @Column(name = "rule_type", length = 24)
    private String ruleType;

    @Column(name = "expression", length = 512)
    private String expression;

    @Column(name = "severity", length = 16)
    private String severity;

    @Column(name = "active")
    private Boolean active;
}
