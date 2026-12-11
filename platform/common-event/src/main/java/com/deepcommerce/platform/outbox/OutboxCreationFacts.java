package com.deepcommerce.platform.outbox;

public record OutboxCreationFacts(
    String tenantId,
    String sourceService,
    Long aggregateVersion,
    String traceId,
    String releaseId,
    String correlationId,
    String channel,
    String storeCode,
    String bizKey
) {
    public OutboxCreationFacts {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId is required");
        }
        if (sourceService == null || sourceService.isBlank()) {
            throw new IllegalArgumentException("sourceService is required");
        }
    }
}
