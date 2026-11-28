package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "oms_switch_history")
public class OmsSwitchHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "from_vendor", length = 64)
    private String fromVendor;

    @Column(name = "to_vendor", length = 64)
    private String toVendor;

    @Column(name = "reason", length = 512)
    private String reason;

    @Column(name = "operated_by", length = 64)
    private String operatedBy;

    @CreationTimestamp
    @Column(name = "switched_at", updatable = false)
    private LocalDateTime switchedAt;
}
