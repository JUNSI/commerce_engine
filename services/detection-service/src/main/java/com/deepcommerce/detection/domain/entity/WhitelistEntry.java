package com.deepcommerce.detection.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@Entity
@Table(name = "detection_whitelists", indexes = {
    @Index(name = "idx_wl_type", columnList = "type"),
    @Index(name = "idx_wl_value", columnList = "value")
})
@EqualsAndHashCode(callSuper = true)
public class WhitelistEntry extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "type", length = 16)
    private String type;

    @Column(name = "value", length = 128)
    private String value;

    @Column(name = "reason", length = 256)
    private String reason;
}
