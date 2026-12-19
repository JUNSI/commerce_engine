package com.deepcommerce.cart.domain.entity;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * Bidirectional master-line to checkout-line link for partial checkout traceability.
 */
@Entity
@Table(name = "cart_line_links", indexes = {
    @Index(name = "idx_cart_link_master", columnList = "master_cart_id,master_line_id"),
    @Index(name = "idx_cart_link_checkout", columnList = "checkout_cart_id")
})
@Data
public class CartLineLink {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "master_cart_id", nullable = false, length = 32)
    private String masterCartId;

    @Column(name = "master_line_id", nullable = false, length = 32)
    private String masterLineId;

    @Column(name = "checkout_cart_id", nullable = false, length = 32)
    private String checkoutCartId;

    @Column(name = "checkout_line_id", nullable = false, length = 32)
    private String checkoutLineId;

    @Column(nullable = false)
    private Integer qty;

    @Column(name = "checkout_cart_db_id")
    private Long checkoutCartDbId;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
