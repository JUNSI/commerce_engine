package com.deepcommerce.cart.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "cart_items", indexes = {
    @Index(name = "idx_ci_cart", columnList = "cart_id"),
    @Index(name = "idx_ci_sku", columnList = "sku_id"),
    @Index(name = "idx_ci_status", columnList = "line_status")
})
@EqualsAndHashCode(callSuper = true)
public class CartItem extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_id", nullable = false)
    @JsonIgnore
    private Cart cart;

    @Column(name = "line_id", length = 32)
    private String lineId;

    @Column(name = "sku_id", length = 64)
    private String skuId;

    @Column(name = "qty")
    private Integer qty;

    @Column(name = "transaction_type", length = 24)
    private String transactionType;

    @Column(name = "line_status", length = 16)
    private String lineStatus;

    @Column(name = "master_cart_line_id", length = 32)
    private String masterCartLineId;

    @Column(name = "checkout_cart_line_id", length = 32)
    private String checkoutCartLineId;

    @Column(name = "reservation_expiry_date")
    private LocalDateTime reservationExpiryDate;

    @Column(name = "stock_hold_id", length = 32)
    private String stockHoldId;

    @Column(name = "ndsk")
    private Boolean ndsk;

    @Column(name = "nstk")
    private Boolean nstk;

    @Column(name = "parent_line_id", length = 32)
    private String parentLineId;

    @Column(name = "unit_price_amount", length = 24)
    private String unitPriceAmount;

    @Column(name = "unit_price_currency", length = 8)
    private String unitPriceCurrency;

    /** Value-added services (gift wrap, engraving, etc.) serialized as JSON; preserved across split checkout. */
    @Column(name = "vas_services", columnDefinition = "TEXT")
    private String vasServices;

    /** Price composition snapshot (base, tax, discount ...), serialized as JSON; never fabricated when absent. */
    @Column(name = "price_breakdown", columnDefinition = "TEXT")
    private String priceBreakdown;
}
