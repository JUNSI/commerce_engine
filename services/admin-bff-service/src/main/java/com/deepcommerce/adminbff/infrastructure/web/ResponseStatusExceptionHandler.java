package com.deepcommerce.adminbff.infrastructure.web;

import com.deepcommerce.adminbff.application.ServiceRegistryUnavailableException;
import com.deepcommerce.common.web.dto.Result;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.server.ResponseStatusException;

@ControllerAdvice
public class ResponseStatusExceptionHandler {

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Result<Void>> handleResponseStatusException(ResponseStatusException e) {
        String code = String.valueOf(e.getStatusCode().value());
        String message = e.getReason() != null ? e.getReason() : e.getMessage();
        return ResponseEntity.status(e.getStatusCode())
                .body(Result.error(code, message));
    }

    @ExceptionHandler(ServiceRegistryUnavailableException.class)
    public ResponseEntity<Result<Void>> handleRegistryUnavailable(ServiceRegistryUnavailableException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Result.error("503", e.getMessage()));
    }
}
