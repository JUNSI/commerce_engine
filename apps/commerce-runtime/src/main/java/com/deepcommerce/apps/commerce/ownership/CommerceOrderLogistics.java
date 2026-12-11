package com.deepcommerce.apps.commerce.ownership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Queries logistics information for orders.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CommerceOrderLogistics {

    public record ShipmentInfo(
        String trackingNo,
        String carrier,
        String status,
        java.time.Instant shippedAt
    ) {}

    public Optional<ShipmentInfo> findByOrderNo(String orderNo) {
        return Optional.empty();
    }

    public List<ShipmentInfo> findByTenantId(String tenantId) {
        return List.of();
    }
}
