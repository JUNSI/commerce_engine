package com.deepcommerce.common.web.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Interceptor that attaches idempotency metadata to the request attribute map
 * so downstream components (aspects, filters) can access it uniformly.
 */
public class IdempotencyKeyInterceptor implements HandlerInterceptor {

    public static final String HEADER_NAME = "Idempotency-Key";
    public static final String REPLAY_HEADER = "Idempotent-Replay";
    public static final String ATTR_KEY = "idempotency.key";
    public static final String ATTR_REPLAY = "idempotency.replay";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String key = request.getHeader(HEADER_NAME);
        if (key != null && !key.isBlank()) {
            request.setAttribute(ATTR_KEY, key);
        }
        String replay = request.getHeader(REPLAY_HEADER);
        if (replay != null && !replay.isBlank()) {
            request.setAttribute(ATTR_REPLAY, replay);
        }
        return true;
    }
}
