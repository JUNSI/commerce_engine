package com.deepcommerce.saga.application;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Expected saga governance error mapped to an explicit HTTP status and structured body.
 * Never allows fake 200 success responses for missing/rejected/failed operations.
 */
@Getter
public class SagaApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Map<String, Object> details;

    public SagaApiException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    public SagaApiException(HttpStatus status, String code, String message, Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details == null ? new LinkedHashMap<>() : new LinkedHashMap<>(details);
    }

    public static SagaApiException notFound(String message) {
        return new SagaApiException(HttpStatus.NOT_FOUND, "404", message);
    }

    public static SagaApiException badRequest(String message, Map<String, Object> details) {
        return new SagaApiException(HttpStatus.BAD_REQUEST, "400", message, details);
    }

    public static SagaApiException forbidden(String message, Map<String, Object> details) {
        return new SagaApiException(HttpStatus.FORBIDDEN, "403", message, details);
    }

    public static SagaApiException conflict(String message, Map<String, Object> details) {
        return new SagaApiException(HttpStatus.CONFLICT, "409", message, details);
    }

    public static SagaApiException unauthorized(String message) {
        return new SagaApiException(HttpStatus.UNAUTHORIZED, "401", message);
    }
}
