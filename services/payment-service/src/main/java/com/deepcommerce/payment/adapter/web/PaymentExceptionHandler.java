package com.deepcommerce.payment.adapter.web;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = "com.deepcommerce.payment")
public class PaymentExceptionHandler {

    @ExceptionHandler(DcException.class)
    public ResponseEntity<Result<Void>> handle(DcException e) {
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
        String code = e.getErrorCode() == null ? "ERROR" : e.getErrorCode().getCode();
        return ResponseEntity.status(status)
            .body(Result.error(code, e.getMessage(), TraceContext.getOrCreate()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Result<Void>> handleIllegalArgument(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Result.error(
            DcErrorCode.INVALID_REQUEST.getCode(),
            e.getMessage() == null ? "Invalid request" : e.getMessage(),
            TraceContext.getOrCreate()));
    }
}
