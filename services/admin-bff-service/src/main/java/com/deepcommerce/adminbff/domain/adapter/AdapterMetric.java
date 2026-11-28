package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Aggregated runtime metrics for an adapter (hourly window).
 */
@Data
@Entity
@Table(name = "adapter_metrics")
public class AdapterMetric {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "adapter_vendor", nullable = false, length = 64)
    private String adapterVendor;

    @Column(name = "window_start", nullable = false)
    private LocalDateTime windowStart;

    @Column(name = "window_end", nullable = false)
    private LocalDateTime windowEnd;

    @Column(name = "total_calls")
    private Integer totalCalls;

    @Column(name = "success_calls")
    private Integer successCalls;

    @Column(name = "failure_calls")
    private Integer failureCalls;

    @Column(name = "success_rate", precision = 5, scale = 2)
    private BigDecimal successRate;

    @Column(name = "avg_latency_ms")
    private Integer avgLatencyMs;

    @Column(name = "p99_latency_ms")
    private Integer p99LatencyMs;

    @Column(name = "qps")
    private Integer qps;
}
