package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.*;

import java.math.BigDecimal;
import java.time.Instant;

/** Private Commerce projection snapshot, not a replacement for a frozen public domain-event contract. */
public record OrderSearchProjection(long orderId, long version,
        String tenantId, String maisonId, String marketId, String sellingLegalEntityId,
        String orderNo, String externalOrderNumber, String channel, String status,
        Long customerId, String customerExternalId, BigDecimal totalAmount, String currency,
        String riskDecision, String ecomManagerDecision, Instant createdAt) {
    public static final String EVENT_TYPE = "ce.internal.commerce.order.search.v1";
    public static final String ROUTING_KEY = "commerce.order.search.projection";

    public OrderSearchProjection {
        if (orderId <= 0 || version < 0) throw new IllegalArgumentException("Persisted order identity/version required");
        // Preserve exact independent selling identities, never infer tenant from a brand or search thread.
        new TransactionScope(new TenantId(tenantId), new MaisonId(maisonId), new MarketId(marketId),
                new SellingLegalEntityId(sellingLegalEntityId));
    }

    public static OrderSearchProjection capture(Order order, TransactionScope scope) {
        if (order.getId() == null || order.getVersion() == null) throw new IllegalArgumentException("Persist and flush order first");
        return new OrderSearchProjection(order.getId(), order.getVersion(), scope.tenantId().value(),
                scope.maisonId().value(), scope.marketId().value(), scope.sellingLegalEntityId().value(),
                order.getOrderNo(), order.getExternalOrderNumber(), order.getChannel(), order.getStatus(),
                order.getCustomerId(), order.getCustomerExternalId(), order.getTotalAmount(), order.getCurrency(),
                order.getRiskDecision(), order.getEcomManagerDecision(), order.getCreatedAt());
    }

    public TransactionScope scope() {
        return new TransactionScope(new TenantId(tenantId), new MaisonId(maisonId), new MarketId(marketId),
                new SellingLegalEntityId(sellingLegalEntityId));
    }
}
