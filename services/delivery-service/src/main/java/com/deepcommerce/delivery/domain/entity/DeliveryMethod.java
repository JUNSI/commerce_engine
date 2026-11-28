package com.deepcommerce.delivery.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@Data
@Entity
@Table(name = "deliverys")
@EqualsAndHashCode(callSuper = true)
public class DeliveryMethod extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "method_code", nullable = false, unique = true, length = 32)
    private String methodCode;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(nullable = false, length = 32)
    private String provider;

    @Column(nullable = false, length = 16)
    private String type;

    @Column(length = 256)
    private String description;

    @Column(name = "base_fee", nullable = false, precision = 12, scale = 2)
    private BigDecimal baseFee = BigDecimal.ZERO;

    @Column(name = "weight_fee_rate", nullable = false, precision = 12, scale = 4)
    private BigDecimal weightFeeRate = BigDecimal.ZERO;

    @Column(name = "free_threshold", precision = 12, scale = 2)
    private BigDecimal freeThreshold;

    @Column(name = "max_weight_kg", precision = 8, scale = 2)
    private BigDecimal maxWeightKg;

    @Column(name = "estimated_days_min")
    private Integer estimatedDaysMin;

    @Column(name = "estimated_days_max")
    private Integer estimatedDaysMax;

    @Column(name = "country_code", nullable = false, length = 4)
    private String countryCode = "CN";

    @Column(name = "region_codes", length = 256)
    private String regionCodes;

    @Column(nullable = false)
    private Boolean express = false;

    @Column(name = "cod_supported", nullable = false)
    private Boolean codSupported = false;

    @Column(name = "pickup_supported", nullable = false)
    private Boolean pickupSupported = false;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder = 0;

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";
}
