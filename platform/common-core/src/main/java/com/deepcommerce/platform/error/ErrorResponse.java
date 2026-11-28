package com.deepcommerce.platform.error;

import lombok.Value;
import java.util.List;

@Value
public class ErrorResponse {
    String code;
    String message;
    List<String> details;
    boolean retryable;
    String traceId;
}
