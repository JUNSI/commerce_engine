package com.deepcommerce.common.web.idempotency;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public final class IdempotencyKeyExtractor {

    public static final String HEADER_NAME = "Idempotency-Key";
    public static final String REPLAY_HEADER = "Idempotent-Replay";

    private IdempotencyKeyExtractor() {
    }

    public static String extract() {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            return null;
        }
        HttpServletRequest request = attrs.getRequest();
        return request.getHeader(HEADER_NAME);
    }
}
