package com.deepcommerce.cart.domain.entity;

import com.deepcommerce.platform.entity.AuditEntity;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Entity
@Table(name = "carts", indexes = {
    @Index(name = "idx_cart_customer", columnList = "customer_id"),
    @Index(name = "idx_cart_master", columnList = "master_cart_id"),
    @Index(name = "idx_cart_status", columnList = "cart_status")
})
@EqualsAndHashCode(callSuper = true)
public class Cart extends AuditEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "cart_no", nullable = false, updatable = false, length = 32)
    private String cartNo;

    @Column(name = "type", length = 24)
    private String type;

    @Column(name = "channel", length = 16)
    private String channel;

    @Column(name = "sub_channel", length = 32)
    private String subChannel;

    @Column(name = "store", length = 64)
    private String store;

    @Column(name = "boutique_code", length = 32)
    private String boutiqueCode;

    @Column(name = "created_by_sales_rep_id", length = 32)
    private String createdBySalesRepId;

    @Column(name = "customer_id", length = 64)
    private String customerId;

    @Column(name = "customer_external_id", length = 64)
    private String customerExternalId;

    @Column(name = "guest")
    private Boolean guest;

    @Column(name = "master_cart_id", length = 32)
    private String masterCartId;

    @Column(name = "cart_status", length = 24)
    private String cartStatus;

    @Column(name = "currency", length = 8)
    private String currency;

    @Column(name = "payment_id", length = 64)
    private String paymentId;

    @Column(name = "payment_state", length = 16)
    private String paymentState;

    @Column(name = "reservation_expiry_date")
    private LocalDateTime reservationExpiryDate;

    @Column(name = "order_reason", length = 32)
    private String orderReason;

    @Column(name = "shipping_address", length = 512)
    private String shippingAddress;

    @Column(name = "billing_address", length = 512)
    private String billingAddress;

    @Column(name = "invoice_type", length = 16)
    private String invoiceType;

    @Column(name = "total_amount", length = 24)
    private String totalAmount;

    @Column(name = "consents", columnDefinition = "TEXT")
    private String consents;

    @Column(name = "comments", columnDefinition = "TEXT")
    private String comments;

    @Column(name = "shipping_address_snapshot", columnDefinition = "TEXT")
    private String shippingAddressSnapshot;

    @Column(name = "billing_address_snapshot", columnDefinition = "TEXT")
    private String billingAddressSnapshot;

    @Column(name = "edd_preference", length = 64)
    private String eddPreference;

    @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("id ASC")
    private List<CartItem> items = new ArrayList<>();
}
