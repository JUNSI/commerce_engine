package com.deepcommerce.platform.result;

import lombok.Value;

@Value
public class Result<T> {
    T data;
    String traceId;

    public static <T> Result<T> ok(T data, String traceId) {
        return new Result<>(data, traceId);
    }

    public static <T> Result<T> ok(String traceId) {
        return new Result<>(null, traceId);
    }
}
