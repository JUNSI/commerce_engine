package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * Health check probe result history for an adapter.
 */
@Data
@Entity
@Table(name = "adapter_health_checks")
public class AdapterHealthCheck {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "adapter_vendor", nullable = false, length = 64)
    private String adapterVendor;

    @Column(name = "probe_type", length = 32)
    private String probeType;

    @Column(name = "probe_url", length = 512)
    private String probeUrl;

    @Column(name = "result", length = 32)
    private String result;

    @Column(name = "result_detail", length = 512)
    private String resultDetail;

    @Column(name = "response_time_ms")
    private Integer responseTimeMs;

    @CreationTimestamp
    @Column(name = "checked_at", updatable = false)
    private LocalDateTime checkedAt;
}
