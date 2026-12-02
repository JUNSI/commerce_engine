package com.deepcommerce.order.domain.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.Objects;

@Entity
@Table(name = "order_ownership")
public class OrderOwnership {
    @Id
    @Column(name = "order_id", updatable = false)
    private Long orderId;

    @Column(name = "order_no", nullable = false, updatable = false, length = 32)
    private String orderNo;

    @Column(name = "tenant_id", length = 64, nullable = false, updatable = false)
    private String tenantId;

    @Column(name = "maison_id", length = 64, nullable = false, updatable = false)
    private String maisonId;

    @Column(name = "market_id", length = 64, nullable = false, updatable = false)
    private String marketId;

    @Column(name = "selling_legal_entity_id", length = 64, nullable = false, updatable = false)
    private String sellingLegalEntityId;

    @Column(name = "guest_owner_key", updatable = false, length = 32)
    private byte[] guestOwnerKey;

    @Version
    private Long version;

    protected OrderOwnership() {
    }

    public OrderOwnership(Long orderId, String orderNo, TransactionScope scope) {
        this(orderId, orderNo, scope, null);
    }

    public OrderOwnership(Long orderId, String orderNo, TransactionScope scope, byte[] guestOwnerKey) {
        this.orderId = Objects.requireNonNull(orderId, "orderId");
        this.orderNo = Objects.requireNonNull(orderNo, "orderNo");
        tenantId = scope.tenantId().value();
        maisonId = scope.maisonId().value();
        marketId = scope.marketId().value();
        sellingLegalEntityId = scope.sellingLegalEntityId().value();
        this.guestOwnerKey = guestOwnerKey == null ? null : guestOwnerKey.clone();
    }
}
