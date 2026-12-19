package com.deepcommerce.apps.commerce.quote;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "order_quote_links")
@Data
public class OrderQuoteLink {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 64)
    private String tenantId;

    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "order_no", nullable = false, length = 64)
    private String orderNo;

    @Column(name = "quote_no", nullable = false, length = 64)
    private String quoteNo;

    @Column(name = "command_id", length = 64)
    private String commandId;

    @Column(name = "cart_no", length = 64)
    private String cartNo;

    @Column(name = "checkout_cart_no", length = 64)
    private String checkoutCartNo;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }
}
