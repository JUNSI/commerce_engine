package com.deepcommerce.cart.adapter.web;

import com.deepcommerce.common.web.idempotency.IdempotencyConflictException;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import jakarta.persistence.OptimisticLockException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@RestControllerAdvice(basePackages = "com.deepcommerce.cart")
public class CartExceptionHandler {

    @ExceptionHandler(DcException.class)
    public ResponseEntity<Map<String, Object>> handleDcException(DcException e) {
        HttpStatus status = statusFor(e.getErrorCode());
        log.warn("Cart request rejected: code={} message={}", e.getErrorCode(), e.getMessage());
        return build(status, e.getErrorCode().getCode(), e.getMessage());
    }

    @ExceptionHandler({OptimisticLockException.class, ObjectOptimisticLockingFailureException.class,
        ConcurrencyFailureException.class, IdempotencyConflictException.class})
    public ResponseEntity<Map<String, Object>> handleConflict(Exception e) {
        log.warn("Cart concurrent update conflict: {}", e.getMessage());
        return build(HttpStatus.CONFLICT, "DC-COM-003",
            e instanceof IdempotencyConflictException ? e.getMessage() : "Concurrent cart update conflict");
    }

    private HttpStatus statusFor(DcErrorCode code) {
        return switch (code) {
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case NOT_FOUND, ORDER_NOT_FOUND, PAYMENT_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT, CONCURRENT_UPDATE, INVALID_STATE_TRANSITION -> HttpStatus.CONFLICT;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }

    private ResponseEntity<Map<String, Object>> build(HttpStatus status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("traceId", TraceContext.getOrCreate());
        return ResponseEntity.status(status).body(body);
    }
}
