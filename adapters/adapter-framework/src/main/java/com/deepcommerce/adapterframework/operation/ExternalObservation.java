package com.deepcommerce.adapterframework.operation;

import java.util.Objects;

/** A connector must interpret its provider's business response explicitly. HTTP 2xx is insufficient. */
public record ExternalObservation(OperationStatus status, String externalOperationId, String reasonCode) {
    public ExternalObservation {
        Objects.requireNonNull(status, "Status required");
        if (status == OperationStatus.SUCCEEDED && (externalOperationId == null || externalOperationId.isBlank())) {
            throw new IllegalArgumentException("Success requires the external operation ID");
        }
        if (reasonCode == null || reasonCode.isBlank()) throw new IllegalArgumentException("Reason code required");
    }
}
