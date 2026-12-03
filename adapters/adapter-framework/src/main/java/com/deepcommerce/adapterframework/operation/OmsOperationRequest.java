package com.deepcommerce.adapterframework.operation;

import java.util.Objects;

public record OmsOperationRequest(OperationScope scope, String requestReference, OmsCommand command) {
    public OmsOperationRequest {
        Objects.requireNonNull(scope, "Scope required");
        Objects.requireNonNull(command, "Command required");
        if (requestReference == null || requestReference.isBlank()) throw new IllegalArgumentException("Request reference required");
    }

    public boolean query() { return command instanceof OmsCommand.QueryOriginal; }
}
