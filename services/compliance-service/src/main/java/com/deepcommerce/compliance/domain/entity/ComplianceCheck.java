package com.deepcommerce.compliance.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@Entity
@Table(name = "compliance_checks")
@EqualsAndHashCode(callSuper = true)
public class ComplianceCheck extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "check_no", nullable = false, unique = true, length = 32)
    private String checkNo;

    @Column(name = "order_id", length = 64)
    private String orderId;

    @Column(name = "customer_id", length = 64)
    private String customerId;

    @Column(name = "passed")
    private Boolean passed;

    @Column(name = "result_json", length = 2000)
    private String resultJson;

    @Column(name = "channel", length = 16)
    private String channel;

    @Column(name = "rule_id", length = 64)
    private String ruleId;

    @Column(name = "rule_version", length = 16)
    private String ruleVersion;
}
