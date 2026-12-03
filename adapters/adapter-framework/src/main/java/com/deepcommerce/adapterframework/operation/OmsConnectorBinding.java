package com.deepcommerce.adapterframework.operation;

import java.util.Objects;

/** Explicit deployment binding for a typed OMS operation route. */
public record OmsConnectorBinding(OperationScope scope, OmsOperationConnector adapter, ConnectorPolicy policy) {
    public OmsConnectorBinding(OperationScope scope, OmsOperationConnector adapter) {
        this(scope, adapter, ConnectorPolicy.defaults());
    }

    public OmsConnectorBinding {
        Objects.requireNonNull(scope, "Connector scope required");
        Objects.requireNonNull(adapter, "Connector required");
        Objects.requireNonNull(policy, "Connector policy required");
        if (!scope.connectorId().equals(adapter.vendor())) {
            throw new IllegalArgumentException("OMS provider does not match its configured connector ID");
        }
    }
}
