package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

@ControllerAdvice
public class PermissionExceptionHandler {

    @ExceptionHandler(DcException.class)
    public ResponseEntity<Result<Void>> handleDcException(DcException e) {
        HttpStatus status = switch (e.getErrorCode() == null ? DcErrorCode.INTERNAL_ERROR : e.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND, ORDER_NOT_FOUND, PAYMENT_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT, INVALID_STATE_TRANSITION, CONCURRENT_UPDATE, ORDER_IDEMPOTENT -> HttpStatus.CONFLICT;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case DOWNSTREAM_ERROR, DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.FORBIDDEN;
        };
        if (status == HttpStatus.FORBIDDEN && e.getMessage() != null
                && e.getMessage().contains("Authentication required")) {
            status = HttpStatus.UNAUTHORIZED;
        }
        return ResponseEntity.status(status)
                .body(Result.error(String.valueOf(status.value()), e.getMessage()));
    }
}
