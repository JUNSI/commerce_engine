package com.deepcommerce.cart.domain.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.Objects;

@Entity
@Table(name = "cart_ownership")
public class CartOwnership {
    @Id
    @Column(name = "cart_id", updatable = false)
    private Long cartId;

    @Column(name = "tenant_id", nullable = false, updatable = false, length = 64)
    private String tenantId;

    @Column(name = "maison_id", nullable = false, updatable = false, length = 64)
    private String maisonId;

    @Column(name = "market_id", nullable = false, updatable = false, length = 64)
    private String marketId;

    @Column(name = "selling_legal_entity_id", nullable = false, updatable = false, length = 64)
    private String sellingLegalEntityId;

    @Column(name = "guest_owner_key", updatable = false, length = 32)
    private byte[] guestOwnerKey;

    @Version
    private Long version;

    protected CartOwnership() {
    }

    public CartOwnership(Long cartId, TransactionScope scope) {
        this(cartId, scope, null);
    }

    public CartOwnership(Long cartId, TransactionScope scope, byte[] guestOwnerKey) {
        this.cartId = Objects.requireNonNull(cartId, "cartId");
        tenantId = scope.tenantId().value();
        maisonId = scope.maisonId().value();
        marketId = scope.marketId().value();
        sellingLegalEntityId = scope.sellingLegalEntityId().value();
        this.guestOwnerKey = guestOwnerKey == null ? null : guestOwnerKey.clone();
    }
}
