package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "call_logs")
public class CallLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "adapter_vendor", nullable = false, length = 64)
    private String adapterVendor;

    @Column(name = "adapter_type", nullable = false, length = 32)
    private String adapterType;

    @Column(name = "method", length = 64)
    private String method;

    @Column(name = "request_id", length = 64)
    private String requestId;

    @Column(name = "status", length = 32)
    private String status;

    @Column(name = "duration_ms")
    private Integer durationMs;

    @Column(name = "request_body", length = 2048)
    private String requestBody;

    @Column(name = "response_body", length = 2048)
    private String responseBody;

    @Column(name = "error_message", length = 512)
    private String errorMessage;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
