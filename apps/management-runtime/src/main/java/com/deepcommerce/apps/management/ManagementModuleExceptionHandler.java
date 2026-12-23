package com.deepcommerce.apps.management;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Error envelope for management-runtime embedded module endpoints (notification,
 * MyAccess staff sync). Maps fail-closed dependency refusals to 503 instead of the
 * shared handler's generic 500.
 */
@RestControllerAdvice(basePackages = "com.deepcommerce.apps.management")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ManagementModuleExceptionHandler {

    @ExceptionHandler(DcException.class)
    public ResponseEntity<Result<Void>> handleDcException(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status)
            .body(Result.error(e.getErrorCode().getCode(), e.getMessage(), TraceContext.getOrCreate()));
    }
}
