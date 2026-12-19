package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.UUID;

@RestController
@Profile("commerce-api")
class CustomerOrderEndpoint {
    private final CustomerOrderReads reads;

    CustomerOrderEndpoint(CustomerOrderReads reads) { this.reads = reads; }

    @GetMapping("/api/v1/orders/by-order-no/{number}")
    ResponseEntity<?> get(HttpServletRequest request, @PathVariable("number") String number) {
        var trace = UUID.randomUUID().toString().replace("-", "");
        var cache = CacheControl.noStore();
        try {
            var detail = reads.read(Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION)),
                    Collections.list(request.getHeaders(OwnershipEnforcementFilter.HEADER_TENANT_ID)), number);
            return ResponseEntity.ok().cacheControl(cache).body(Result.ok(detail, trace));
        } catch (DcException failure) {
            int status = switch (failure.getErrorCode()) {
                case UNAUTHORIZED -> 401;
                case FORBIDDEN -> 403;
                case INVALID_REQUEST -> 400;
                case ORDER_NOT_FOUND -> 404;
                default -> failure.isRetryable() ? 503 : 500;
            };
            var code = failure.getErrorCode();
            return ResponseEntity.status(status).cacheControl(cache)
                    .body(new Failure(code.getCode(), code.getMessage(), trace, System.currentTimeMillis()));
        }
    }

    record Failure(String code, String message, String traceId, long timestamp) {}
}
