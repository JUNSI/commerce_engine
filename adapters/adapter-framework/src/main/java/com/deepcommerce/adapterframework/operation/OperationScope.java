package com.deepcommerce.adapterframework.operation;

/** Explicit caller scope. Authentication of this context belongs to P0-05. */
public record OperationScope(String tenantId, String connectorId) {
    public OperationScope {
        if (tenantId == null || tenantId.isBlank() || connectorId == null || connectorId.isBlank()) {
            throw new IllegalArgumentException("Tenant and connector are required");
        }
    }
}
