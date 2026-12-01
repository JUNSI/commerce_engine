package com.deepcommerce.adapterframework.operation;

import com.deepcommerce.adapterframework.spi.OmsAdapter;

import java.util.Objects;

/** Explicit deployment binding for a typed OMS operation route. */
public record OmsConnectorBinding(OperationScope scope, OmsAdapter adapter) {
    public OmsConnectorBinding {
        Objects.requireNonNull(scope, "Connector scope required");
        Objects.requireNonNull(adapter, "Connector required");
        if (!scope.connectorId().equals(adapter.vendor())) {
            throw new IllegalArgumentException("OMS provider does not match its configured connector ID");
        }
    }
}
