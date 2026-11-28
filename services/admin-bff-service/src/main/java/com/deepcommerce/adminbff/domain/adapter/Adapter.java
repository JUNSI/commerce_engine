package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "adapters")
public class Adapter {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "vendor", nullable = false, length = 64, unique = true)
    private String vendor;

    @Column(name = "display_name", nullable = false, length = 128)
    private String displayName;

    @Column(name = "type", nullable = false, length = 32)
    private String type;

    @Column(name = "version", length = 32)
    private String version;

    @Column(name = "capabilities", length = 512)
    private String capabilities;

    @Column(name = "protocol", length = 32)
    private String protocol;

    @Column(name = "base_url", length = 256)
    private String baseUrl;

    @Column(name = "weight")
    private Integer weight;

    @Column(name = "health_status", length = 32)
    private String healthStatus;

    @Column(name = "description", length = 512)
    private String description;

    @Column(name = "active")
    private Boolean active;

    @Column(name = "last_heartbeat")
    private LocalDateTime lastHeartbeat;

    // ========== Governance: Connection Config ==========
    @Column(name = "endpoint_url", length = 512)
    private String endpointUrl;

    @Column(name = "timeout_ms")
    private Integer timeoutMs;

    @Column(name = "retry_policy", length = 256)
    private String retryPolicy;

    @Column(name = "auth_type", length = 32)
    private String authType;

    @Convert(converter = AuthConfigConverter.class)
    @Column(name = "auth_config_hint", length = 512)
    private String authConfigHint;

    // ========== Governance: Resilience ==========
    @Column(name = "circuit_breaker_enabled")
    private Boolean circuitBreakerEnabled;

    @Column(name = "circuit_breaker_config", length = 256)
    private String circuitBreakerConfig;

    @Column(name = "rate_limit_qps")
    private Integer rateLimitQps;

    @Column(name = "sla_ms")
    private Integer slaMs;

    // ========== Governance: Ownership ==========
    @Column(name = "owner_team", length = 64)
    private String ownerTeam;

    @Column(name = "doc_url", length = 256)
    private String docUrl;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
