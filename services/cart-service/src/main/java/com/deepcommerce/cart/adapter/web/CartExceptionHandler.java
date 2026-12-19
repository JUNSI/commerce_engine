package com.deepcommerce.cart.adapter.web;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Cart-service scoped exception handler.
 * Does not modify shared platform handlers; isolates cart-domain error mapping.
 */
@Slf4j
@RestControllerAdvice(basePackages = "com.deepcommerce.cart.adapter.web")
public class CartExceptionHandler {

    @ExceptionHandler(DcException.class)
    public ResponseEntity<Result<Void>> handleDcException(DcException e) {
        HttpStatus status = mapErrorCode(e.getErrorCode());
        String traceId = TraceContext.getOrCreate();

        if (status.is5xxServerError()) {
            log.error("Cart DcException [{}] trace={}: {}",
                    e.getErrorCode().getCode(), traceId, e.getMessage(), e);
        } else {
            log.warn("Cart DcException [{}] trace={}: {}",
                    e.getErrorCode().getCode(), traceId, e.getMessage());
        }

        // Sanitized: never expose raw internal messages to the client.
        String clientMessage = sanitizeMessage(e.getErrorCode(), status);
        return ResponseEntity.status(status)
                .body(Result.error(e.getErrorCode().getCode(), clientMessage));
    }

    private HttpStatus mapErrorCode(DcErrorCode errorCode) {
        return switch (errorCode) {
            case NOT_FOUND, ORDER_NOT_FOUND, PAYMENT_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT, CONCURRENT_UPDATE, ORDER_IDEMPOTENT, INVENTORY_INSUFFICIENT -> HttpStatus.CONFLICT;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case INTERNAL_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
            case PAYMENT_FAILED, INVENTORY_RESERVE_FAILED, DOWNSTREAM_ERROR -> HttpStatus.BAD_GATEWAY;
            case COMPLIANCE_CHECK_FAILED, DETECTION_RISK_REJECT -> HttpStatus.UNPROCESSABLE_ENTITY;
            default -> HttpStatus.BAD_REQUEST;
        };
    }

    private String sanitizeMessage(DcErrorCode errorCode, HttpStatus status) {
        if (status.is5xxServerError()) {
            return "Internal server error";
        }
        // Use the enum-defined message instead of the exception's raw message.
        return errorCode.getMessage();
    }
}
