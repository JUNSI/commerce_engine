package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.platform.security.identity.VerifiedIdentity;
import com.deepcommerce.platform.security.identity.VerifiedIdentityContext;
import com.deepcommerce.platform.security.permission.PermissionCatalog;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.security.permission.RequireStepUp;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Verifies that the request carries a valid verified identity and enforces
 * {@link RequirePermission} on Integration Runtime endpoints. Identity and scope are
 * established only by the shared {@code OwnershipEnforcementFilter}; this interceptor
 * never trusts headers directly and never falls back to hard-coded secrets.
 */
@Slf4j
@Component
@Profile("integration-api")
public class IntegrationPermissionInterceptor implements HandlerInterceptor {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Value("${ce.integration.auth.mode:jwt}")
    private String authMode;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        String mode = authMode == null ? "jwt" : authMode.trim().toLowerCase();
        if ("off".equals(mode)) {
            log.warn("Integration permission enforcement is disabled by ce.integration.auth.mode=off");
            return true;
        }

        RequirePermission permission = AnnotatedElementUtils.findMergedAnnotation(
            handlerMethod.getMethod(), RequirePermission.class);
        if (permission == null) {
            permission = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getBeanType(), RequirePermission.class);
        }
        if (permission == null) {
            log.error("Permission denied: endpoint {}#{} is missing @RequirePermission",
                handlerMethod.getBeanType().getSimpleName(), handlerMethod.getMethod().getName());
            writeError(response, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN",
                "Endpoint is not authorized by a @RequirePermission declaration");
            return false;
        }

        VerifiedIdentity identity = VerifiedIdentityContext.get().orElse(null);
        if (identity == null) {
            log.warn("Unauthenticated access attempt to {} {}", request.getMethod(), request.getRequestURI());
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED",
                "Authentication required");
            return false;
        }
        Set<String> roles = identity.roles();
        boolean allowed = false;
        for (String candidate : permission.value().split("\\|")) {
            if (identity.hasPermission(candidate.trim())) {
                allowed = true;
                break;
            }
        }
        if (!allowed) {
            log.warn("Permission denied: user={} roles={} attempted {} {} (required={})",
                    identity.subject(), roles, request.getMethod(), request.getRequestURI(), permission.value());
            writeError(response, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN",
                "Permission denied: " + permission.value());
            return false;
        }
        RequireStepUp explicitStepUp = AnnotatedElementUtils.findMergedAnnotation(
            handlerMethod.getMethod(), RequireStepUp.class);
        if (explicitStepUp == null) {
            explicitStepUp = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getBeanType(), RequireStepUp.class);
        }
        if ((explicitStepUp != null || PermissionCatalog.requiresStepUp(permission.value()))
                && !identity.isMfaAuthenticated()) {
            log.warn("Step-up denied: user={} roles={} attempted high-risk {} {} without MFA",
                identity.subject(), roles, request.getMethod(), request.getRequestURI());
            writeError(response, HttpServletResponse.SC_FORBIDDEN, "STEP_UP_REQUIRED",
                "High-risk operation requires MFA/step-up authentication: " + permission.value());
            return false;
        }
        IntegrationRequestContext.set(new IntegrationRequestContext.Identity(
            identity.subject(), identity.username(), roles, request.getHeader("X-CE-Workspace-Id")));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        IntegrationRequestContext.clear();
    }

    private static void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(MAPPER.writeValueAsString(
            Result.error(code, message, TraceContext.getOrCreate())));
    }
}
