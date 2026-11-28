package com.deepcommerce.configuration.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Entity
@Table(name = "config_history")
@Data
@EqualsAndHashCode(callSuper = true)
public class ConfigHistory extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "config_key", nullable = false, length = 128)
    private String configKey;

    @Column(name = "config_value", columnDefinition = "TEXT")
    private String configValue;

    @Column(length = 32)
    private String scope;

    @Column(name = "changed_by", nullable = false, length = 64)
    private String changedBy;

    @Column(name = "change_type", nullable = false, length = 16)
    private String changeType;

    @Column(name = "previous_value", columnDefinition = "TEXT")
    private String previousValue;

    @Column(name = "approval_instance_no", length = 32)
    private String approvalInstanceNo;
}
