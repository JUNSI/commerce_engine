package com.deepcommerce.detection.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@Entity
@Table(name = "risk_checks")
@EqualsAndHashCode(callSuper = true)
public class RiskCheck extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "check_no", nullable = false, unique = true, length = 32)
    private String checkNo;

    @Column(name = "order_id", length = 64)
    private String orderId;

    @Column(name = "customer_id", length = 64)
    private String customerId;

    @Column(name = "risk_score")
    private Integer riskScore;

    @Column(name = "decision", length = 16)
    private String decision;

    @Column(name = "triggered_rules_json", length = 2000)
    private String triggeredRulesJson;

    @Column(name = "device_trust_level", length = 16)
    private String deviceTrustLevel;

    @Column(name = "channel", length = 16)
    private String channel;
}
