package com.deepcommerce.configuration.application.service;

/**
 * Scoped key for a management policy release.
 */
public record PolicyScope(String tenantId, String maisonId, String marketId, String sellingEntityId) {
    public static PolicyScope of(String tenantId, String maisonId) {
        return new PolicyScope(tenantId, maisonId, null, null);
    }

    public static PolicyScope parse(String scopeKey) {
        if (scopeKey == null || scopeKey.isBlank()) {
            throw new IllegalArgumentException("scopeKey is required");
        }
        String[] parts = scopeKey.split(":", -1);
        if (parts.length < 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw new IllegalArgumentException(
                    "scopeKey must be tenantId:maisonId[:marketId[:sellingEntityId]]");
        }
        String marketId = parts.length > 2 && !parts[2].isBlank() ? parts[2] : null;
        String sellingEntityId = parts.length > 3 && !parts[3].isBlank() ? parts[3] : null;
        return new PolicyScope(parts[0], parts[1], marketId, sellingEntityId);
    }
}
