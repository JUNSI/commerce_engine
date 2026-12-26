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
        boolean unauthenticated = e.getErrorCode() == DcErrorCode.UNAUTHORIZED;
        HttpStatus status = unauthenticated ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN;
        return ResponseEntity.status(status)
                .body(Result.error(Integer.toString(status.value()), e.getErrorCode().getMessage()));
    }
}
