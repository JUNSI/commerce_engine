package com.deepcommerce.compliance.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "compliance_blacklist", indexes = {
    @Index(name = "idx_bl_type", columnList = "type"),
    @Index(name = "idx_bl_value", columnList = "value")
})
@EqualsAndHashCode(callSuper = true)
public class BlacklistEntry extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "type", length = 16)
    private String type;

    @Column(name = "value", length = 128)
    private String value;

    @Column(name = "reason", length = 256)
    private String reason;

    @Column(name = "expiry_at")
    private LocalDateTime expiryAt;
}
