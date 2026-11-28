package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.error.DcException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

@ControllerAdvice
public class PermissionExceptionHandler {

    @ExceptionHandler(DcException.class)
    public ResponseEntity<Result<Void>> handleDcException(DcException e) {
        HttpStatus status = HttpStatus.FORBIDDEN;
        String code = "403";
        if (e.getMessage() != null && e.getMessage().contains("Authentication required")) {
            status = HttpStatus.UNAUTHORIZED;
            code = "401";
        }
        return ResponseEntity.status(status)
                .body(Result.error(code, e.getMessage()));
    }
}
