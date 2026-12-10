package com.deepcommerce.cart.domain.ownership;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * Sidecar ownership record for carts.
 */
@Entity
@Table(name = "cart_ownership")
@Data
public class CartOwnership {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "cart_id", nullable = false, unique = true)
    private Long cartId;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", length = 64)
    private String maisonId;

    @Column(name = "market_id", length = 64)
    private String marketId;

    @Column(name = "selling_entity_id", length = 64)
    private String sellingEntityId;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "session_id", length = 255)
    private String sessionId;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;
}
