package com.deepcommerce.payment.domain.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Durable callback receipt used for replay deduplication and rejection auditing.
 */
@Data
@Entity
@Table(name = "payment_callback_receipts")
public class PaymentCallbackReceipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String provider;

    @Column(name = "event_key", nullable = false, unique = true, length = 191)
    private String eventKey;

    @Column(name = "payment_no", length = 64)
    private String paymentNo;

    @Column(name = "payload_hash", length = 128)
    private String payloadHash;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @Column(nullable = false, length = 32)
    private String outcome;
}
