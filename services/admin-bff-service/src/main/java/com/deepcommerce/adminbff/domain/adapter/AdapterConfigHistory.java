package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * Audit trail for adapter configuration changes.
 */
@Data
@Entity
@Table(name = "adapter_config_history")
public class AdapterConfigHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "adapter_vendor", nullable = false, length = 64)
    private String adapterVendor;

    @Column(name = "change_type", length = 32)
    private String changeType;

    @Column(name = "field_name", length = 64)
    private String fieldName;

    @Column(name = "old_value", length = 512)
    private String oldValue;

    @Column(name = "new_value", length = 512)
    private String newValue;

    @Column(name = "changed_by", length = 64)
    private String changedBy;

    @CreationTimestamp
    @Column(name = "changed_at", updatable = false)
    private LocalDateTime changedAt;
}
