package com.deepcommerce.adapterframework.operation;

/** One provider observation per invocation. The runtime owns time, concurrency and retry policy. */
public interface OmsOperationConnector {
    String vendor();
    OperationSource source();
    ExternalObservation observe(OmsOperationRequest request);
}
