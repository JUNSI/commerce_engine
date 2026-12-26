package com.deepcommerce.platform.outbox;

import com.deepcommerce.platform.ownership.ScopeIdentifier;

/** Explicit facts from the owning transaction's trusted assignment and pinned release.
 * No value is inferred from the relay thread or from a default tenant/release/version. */
public record OutboxCreationFacts(String tenantId, String sourceService, Long aggregateVersion,
                                  String traceId, String releaseId, String correlationId,
                                  String channel, String storeCode, String bizKey) {
    public OutboxCreationFacts {
        if (!ScopeIdentifier.isTenant(tenantId)) {
            throw new IllegalArgumentException("tenantId must be an exact, non-reserved tenant identifier");
        }
        required(sourceService, "sourceService", 128);
        required(traceId, "traceId", 64);
        required(releaseId, "releaseId", 128);
        if (aggregateVersion == null || aggregateVersion < 0) {
            throw new IllegalArgumentException("aggregateVersion must be an explicit nonnegative version");
        }
        optional(correlationId, "correlationId", 128);
        optional(channel, "channel", 64);
        optional(storeCode, "storeCode", 64);
        optional(bizKey, "bizKey", 256);
    }

    static void required(String value, String name, int maximum) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(name + " is required and must fit " + maximum + " characters");
        }
    }

    private static void optional(String value, String name, int maximum) {
        if (value != null) required(value, name, maximum);
    }
}
