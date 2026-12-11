package com.deepcommerce.apps.commerce.projection;

public record OrderSearchProjection(
    String orderId,
    Long version,
    String tenantId,
    String orderNo,
    String status,
    String customerId,
    String totalAmount,
    String currency,
    String createdAt
) {}
