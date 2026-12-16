package com.deepcommerce.order.infrastructure.event;

/** Private search materialization. The order database remains authoritative for detail and access. */
public record OrderProjectionSnapshot(long orderId, long version, String tenantId, String maisonId,
                                      String marketId, String sellingLegalEntityId, String orderNo,
                                      String channel, String status, String releaseId) {
    public static final String EVENT_TYPE = "ce.internal.commerce.order.search.v1";
    public static final String ROUTING_KEY = "commerce.order.search.projection";

    public OrderProjectionSnapshot {
        if (orderId <= 0 || version < 0) throw new IllegalArgumentException("Persisted order and version required");
        for (String key : new String[]{tenantId, maisonId, marketId, sellingLegalEntityId, orderNo, channel, status, releaseId}) {
            if (key == null || key.isBlank() || !key.equals(key.strip()) || key.contains("*")
                    || key.codePoints().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Incomplete or ambiguous order projection");
            }
        }
        if ("default".equals(tenantId)) throw new IllegalArgumentException("Explicit tenant required");
    }
}
