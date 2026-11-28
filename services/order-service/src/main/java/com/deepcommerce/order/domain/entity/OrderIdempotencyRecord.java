package com.deepcommerce.order.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * Idempotency record for order creation (R2-503).
 * UK on bizKey ensures replay returns the same order.
 */
@Data
@Entity
@Table(name = "order_idempotency", indexes = {
        @Index(name = "idx_oi_biz_key", columnList = "biz_key")
}, uniqueConstraints = {
        @UniqueConstraint(name = "uk_oi_biz_key", columnNames = {"biz_key"})
})
public class OrderIdempotencyRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "biz_key", nullable = false, length = 128)
    private String bizKey;

    @Column(name = "order_no", nullable = false, length = 32)
    private String orderNo;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "request_hash", length = 64)
    private String requestHash;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
