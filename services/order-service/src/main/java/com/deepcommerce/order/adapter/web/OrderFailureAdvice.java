package com.deepcommerce.order.adapter.web;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.node.NullNode;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Keep order errors correlated without echoing request headers or exception details. */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = OrderController.class)
class OrderFailureAdvice {
    record Failure(String code, String message, NullNode data,
                   String traceId, long timestamp, boolean retryable) {}

    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<Failure> missingHeader() {
        return response(HttpStatus.BAD_REQUEST, DcErrorCode.INVALID_REQUEST, false);
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<Failure> domainFailure(DcException error) {
        HttpStatus status = switch (error.getErrorCode()) {
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case ORDER_NOT_FOUND, NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT, CONCURRENT_UPDATE, INVALID_STATE_TRANSITION -> HttpStatus.CONFLICT;
            case DETECTION_RISK_REJECT, DETECTION_RISK_REVIEW -> HttpStatus.UNPROCESSABLE_ENTITY;
            default -> error.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return response(status, error.getErrorCode(), error.isRetryable());
    }

    private ResponseEntity<Failure> response(HttpStatus status, DcErrorCode code, boolean retryable) {
        return ResponseEntity.status(status).body(new Failure(code.getCode(), code.getMessage(), NullNode.instance,
                TraceContext.getOrCreate(), System.currentTimeMillis(), retryable));
    }
}
