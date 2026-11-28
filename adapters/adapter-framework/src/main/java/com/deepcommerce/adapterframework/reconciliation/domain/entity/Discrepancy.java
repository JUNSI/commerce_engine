package com.deepcommerce.adapterframework.reconciliation.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@Entity
@Table(name = "reconciliation_discrepancies")
@Data
@EqualsAndHashCode(callSuper = true)
public class Discrepancy extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_id")
    private Long taskId;

    @Column(name = "biz_no", length = 128)
    private String bizNo;

    @Column(name = "discrepancy_type", length = 32)
    private String discrepancyType;

    @Column(name = "platform_amount", precision = 18, scale = 2)
    private BigDecimal platformAmount;

    @Column(name = "channel_amount", precision = 18, scale = 2)
    private BigDecimal channelAmount;

    @Column(name = "status", length = 16)
    private String status;

    @Column(name = "reason", length = 512)
    private String reason;

    @Column(name = "resolution", columnDefinition = "TEXT")
    private String resolution;
}
