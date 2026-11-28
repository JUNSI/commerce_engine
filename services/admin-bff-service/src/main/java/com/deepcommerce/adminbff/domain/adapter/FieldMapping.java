package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "field_mappings")
public class FieldMapping {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "adapter_type", nullable = false, length = 32)
    private String adapterType;

    @Column(name = "vendor", nullable = false, length = 64)
    private String vendor;

    @Column(name = "source_field", nullable = false, length = 128)
    private String sourceField;

    @Column(name = "target_field", nullable = false, length = 128)
    private String targetField;

    @Column(name = "transform_rule", length = 256)
    private String transformRule;

    @Column(name = "status", length = 32)
    private String status;

    @Column(name = "active")
    private Boolean active;

    @Column(name = "sort_order")
    private Integer sortOrder;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
