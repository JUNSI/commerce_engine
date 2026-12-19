package com.deepcommerce.payment.adapter.web;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice(basePackages = "com.deepcommerce.payment")
public class PaymentExceptionHandler {

    @ExceptionHandler(DcException.class)
    public ResponseEntity<Map<String, Object>> handle(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case PAYMENT_NOT_FOUND, NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT, ORDER_IDEMPOTENT, CONCURRENT_UPDATE, INVALID_STATE_TRANSITION -> HttpStatus.CONFLICT;
            case PAYMENT_FAILED -> HttpStatus.UNPROCESSABLE_ENTITY;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case DOWNSTREAM_ERROR -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", e.getErrorCode().name());
        body.put("message", e.getMessage());
        return ResponseEntity.status(status).body(body);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of(
            "code", DcErrorCode.INVALID_REQUEST.name(),
            "message", e.getMessage() == null ? "Invalid request" : e.getMessage()));
    }
}
