package com.deepcommerce.common.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Result<T> {

    private String code;
    private String message;
    private T data;
    private Long timestamp;
    private String traceId;

    public static <T> Result<T> ok(T data) {
        return ok(data, null);
    }

    public static <T> Result<T> ok(T data, String traceId) {
        return Result.<T>builder()
                .code("200")
                .message("success")
                .data(data)
                .traceId(traceId)
                .timestamp(Instant.now().toEpochMilli())
                .build();
    }

    public static <T> Result<T> ok() {
        return ok(null);
    }

    public static <T> Result<T> error(String code, String message) {
        return error(code, message, null);
    }

    public static <T> Result<T> error(String code, String message, String traceId) {
        return Result.<T>builder()
                .code(code)
                .message(message)
                .traceId(traceId)
                .timestamp(Instant.now().toEpochMilli())
                .build();
    }

    public static <T> Result<T> error(String code, String message, T data) {
        return Result.<T>builder()
                .code(code)
                .message(message)
                .data(data)
                .timestamp(Instant.now().toEpochMilli())
                .build();
    }

    public static <T> Result<T> fail(String message) {
        return error("500", message);
    }

    public static <T> Result<T> fail(String message, String traceId) {
        return error("500", message, traceId);
    }
}
