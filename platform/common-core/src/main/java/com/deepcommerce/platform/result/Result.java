package com.deepcommerce.platform.result;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Value;

import java.time.Instant;

/**
 * Shared result envelope. Success responses keep the compact {data, traceId} shape
 * (null fields omitted); error responses carry a code/message while staying
 * wire-compatible with existing clients.
 */
@Value
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Result<T> {
    T data;
    String traceId;
    String code;
    String message;
    Long timestamp;

    public static <T> Result<T> ok(T data, String traceId) {
        return new Result<>(data, traceId, null, null, null);
    }

    public static <T> Result<T> ok(String traceId) {
        return new Result<>(null, traceId, null, null, null);
    }

    public static <T> Result<T> error(String code, String message, String traceId) {
        return new Result<>(null, traceId, code, message, Instant.now().toEpochMilli());
    }

    public static <T> Result<T> error(String code, String message) {
        return error(code, message, null);
    }
}
