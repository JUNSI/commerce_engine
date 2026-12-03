package com.deepcommerce.adapterframework.operation;

import java.time.Instant;
import java.util.Objects;

public record ExternalOperationResult(OmsOperationRequest request, OperationStatus status,
                                      String externalOperationId, Instant observedAt,
                                      OperationSource source, String reasonCode) {
    public ExternalOperationResult {
        Objects.requireNonNull(request, "Request required");
        Objects.requireNonNull(observedAt, "Observation time required");
        Objects.requireNonNull(source, "Source required");
        new ExternalObservation(status, externalOperationId, reasonCode);
    }
}
