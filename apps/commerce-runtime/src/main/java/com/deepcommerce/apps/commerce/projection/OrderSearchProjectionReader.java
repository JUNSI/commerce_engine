package com.deepcommerce.apps.commerce.projection;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Reader for order search projections.
 * Provides query capabilities for the order search index.
 */
@Component
public class OrderSearchProjectionReader {

    public Optional<OrderSearchProjection> findByOrderNo(String orderNo) {
        return Optional.empty();
    }

    public List<OrderSearchProjection> findByTenantId(String tenantId) {
        return List.of();
    }
}
