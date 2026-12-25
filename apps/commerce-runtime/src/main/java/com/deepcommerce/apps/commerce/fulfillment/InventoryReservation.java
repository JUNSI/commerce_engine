package com.deepcommerce.apps.commerce.fulfillment;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * CE-side projection of an OMS inventory reservation. The OMS remains the authoritative
 * stock ledger; this row tracks the lifecycle (reserved/released/converted/expired) and
 * external reference for order orchestration and reconciliation.
 */
@Data
@Entity
@Table(name = "commerce_inventory_reservations", uniqueConstraints = {
    @UniqueConstraint(name = "uk_inventory_reservation_no", columnNames = "reservation_no"),
    @UniqueConstraint(name = "uk_inventory_reservation_key", columnNames = {"tenant_id", "idempotency_key"})
}, indexes = {
    @Index(name = "idx_inventory_res_order", columnList = "tenant_id,order_no"),
    @Index(name = "idx_inventory_res_status", columnList = "tenant_id,status,expires_at")
})
public class InventoryReservation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reservation_no", nullable = false, unique = true, length = 64)
    private String reservationNo;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "market_id", length = 64)
    private String marketId;

    @Column(name = "selling_entity_id", length = 64)
    private String sellingEntityId;

    @Column(name = "order_no", nullable = false, length = 64)
    private String orderNo;

    @Column(nullable = false, length = 64)
    private String sku;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "store_code", length = 64)
    private String storeCode;

    @Column(length = 32)
    private String channel;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "external_reference", length = 128)
    private String externalReference;

    @Column(name = "idempotency_key", nullable = false, length = 160)
    private String idempotencyKey;

    @Column(name = "request_hash", length = 64)
    private String requestHash;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "failure_reason", length = 512)
    private String failureReason;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
