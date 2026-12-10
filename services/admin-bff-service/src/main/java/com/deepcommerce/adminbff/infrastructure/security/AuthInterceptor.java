package com.deepcommerce.adminbff.infrastructure.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Populates UserContext from gateway-injected identity headers.
 * Headers: X-User-Id, X-Roles, X-Store-Scope, X-Channel-Scope, X-Brand-Scope, X-Review-Mode, X-Review-Mode-Expiry
 */
@Slf4j
@Component
public class AuthInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String userId = request.getHeader("X-User-Id");
        if (userId == null || userId.isBlank()) {
            // Allow health and public endpoints; protected endpoints will be rejected by PermissionInterceptor
            UserContext.set(UserContext.builder().roles(Collections.emptySet()).build());
            return true;
        }

        Set<String> roles = parseSet(request.getHeader("X-Roles"));
        Set<String> storeScope = parseSet(request.getHeader("X-Store-Scope"));
        Set<String> channelScope = parseSet(request.getHeader("X-Channel-Scope"));
        Set<String> brandScope = parseSet(request.getHeader("X-Brand-Scope"));
        boolean reviewMode = "true".equalsIgnoreCase(request.getHeader("X-Review-Mode"));
        String reviewExpiry = request.getHeader("X-Review-Mode-Expiry");

        UserContext ctx = UserContext.builder()
                .userId(userId)
                .username(request.getHeader("X-Username"))
                .roles(roles)
                .storeScope(storeScope)
                .channelScope(channelScope)
                .brandScope(brandScope)
                .reviewMode(reviewMode)
                .reviewModeExpiry(reviewExpiry)
                .build();

        UserContext.set(ctx);
        log.debug("UserContext set: userId={}, roles={}, reviewMode={}", userId, roles, reviewMode);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        UserContext.clear();
    }

    private Set<String> parseSet(String header) {
        if (header == null || header.isBlank()) return Collections.emptySet();
        return Arrays.stream(header.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> "SUPER_ADMIN".equalsIgnoreCase(s) ? "sys_admin" : s)
                .collect(Collectors.toSet());
    }
}
