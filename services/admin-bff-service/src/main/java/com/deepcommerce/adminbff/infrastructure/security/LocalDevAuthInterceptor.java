package com.deepcommerce.adminbff.infrastructure.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/**
 * Local development auto-authentication interceptor.
 * When running with 'local' profile and no X-User-Id header is present,
 * automatically injects a mock admin user context.
 */
@Slf4j
@Component
@Order(1)
public class LocalDevAuthInterceptor implements HandlerInterceptor {

    @Value("${spring.profiles.active:}")
    private String activeProfile;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!"local".equals(activeProfile)) {
            return true;
        }

        String userId = request.getHeader("X-User-Id");
        if (userId == null || userId.isBlank()) {
            log.debug("Local dev mode: auto-injecting mock admin user context for {}", request.getRequestURI());
            UserContext ctx = UserContext.builder()
                    .userId("local-admin")
                    .username("Local Admin")
                    .roles(Set.of("sys_admin"))
                    .storeScope(Set.of("*"))
                    .channelScope(Set.of("*"))
                    .brandScope(Set.of("*"))
                    .reviewMode(false)
                    .build();
            UserContext.set(ctx);
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        if ("local".equals(activeProfile)) {
            UserContext.clear();
        }
    }
}
