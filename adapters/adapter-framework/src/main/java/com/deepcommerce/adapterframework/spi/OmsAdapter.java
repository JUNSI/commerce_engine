package com.deepcommerce.adapterframework.spi;

import java.util.Map;
import java.time.Instant;
import com.deepcommerce.adapterframework.operation.*;

public interface OmsAdapter {
    String vendor();
    default OperationSource source() { return OperationSource.REAL; }

    /** Typed callers must not infer a business outcome from legacy String methods. */
    default ExternalOperationResult operate(OmsOperationRequest request) {
        return new ExternalOperationResult(request, OperationStatus.MISCONFIGURED, null,
                Instant.now(), source(), "TYPED_OMS_CONTRACT_NOT_CONFIGURED");
    }

    String handoff(Map<String, Object> order);
    String cancel(String orderNo);
    String queryStatus(String orderNo);
    String allocate(String orderNo);
    String ship(String orderNo, String trackingNo);
    String returnOrder(String orderNo, String reason);
    String health();
}
