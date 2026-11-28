package com.deepcommerce.configuration.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Entity
@Table(name = "compliance_rules")
@Data
@EqualsAndHashCode(callSuper = true)
public class ComplianceRule extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String ruleType;
    private String name;
    private String conditionExpr;
    private String action;
    private boolean active;
    private boolean grayScale;
}
