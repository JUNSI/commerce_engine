package com.deepcommerce.platform.idempotency;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * Stores idempotency key → response mapping for replay semantics.
 * Table name pattern: {service}_idempotency (or shared idempotency_records).
 */
@Data
@Entity
@Table(name = "idempotency_records", indexes = {
        @Index(name = "idx_idem_key", columnList = "idempotency_key", unique = true),
        @Index(name = "idx_idem_created", columnList = "created_at")
})
public class IdempotencyRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The idempotency key (usually UUID from header). */
    @Column(name = "idempotency_key", nullable = false, length = 64, unique = true)
    private String idempotencyKey;

    /** Business key derived from payload (optional composite key part). */
    @Column(name = "business_key", length = 256)
    private String businessKey;

    /** HTTP method + path fingerprint for sanity check. */
    @Column(name = "request_fingerprint", length = 512)
    private String requestFingerprint;

    /** Serialized response body (JSON). */
    @Column(name = "response_payload", columnDefinition = "TEXT")
    private String responsePayload;

    /** HTTP status code stored on first success. */
    @Column(name = "response_status")
    private Integer responseStatus;

    /** TTL in minutes (copied from annotation at creation time). */
    @Column(name = "ttl_minutes", nullable = false)
    private Integer ttlMinutes = 1440;

    /** Whether the first request is still in flight (optimistic locking). */
    @Column(name = "in_flight", nullable = false)
    private Boolean inFlight = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
}
