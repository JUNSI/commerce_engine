package com.deepcommerce.common.web.security;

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
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Enforces {@link RequirePermission} on runtime endpoints using the verified token
 * identity bound by {@link com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter}.
 * Never trusts roles/headers supplied directly by callers.
 */
public class RuntimePermissionInterceptor implements HandlerInterceptor {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RequirePermission permission = AnnotatedElementUtils.findMergedAnnotation(
            handlerMethod.getMethod(), RequirePermission.class);
        if (permission == null) {
            permission = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getBeanType(), RequirePermission.class);
        }
        if (permission == null) {
            if (isFailClosedRuntimeController(handlerMethod, request)) {
                writeError(response, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN",
                    "Endpoint is not authorized by a @RequirePermission declaration");
                return false;
            }
            return true;
        }
        VerifiedIdentity identity = VerifiedIdentityContext.get().orElse(null);
        if (identity == null) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED",
                "Authentication required");
            return false;
        }
        boolean allowed = false;
        for (String candidate : permission.value().split("\\|")) {
            if (identity.hasPermission(candidate.trim())) {
                allowed = true;
                break;
            }
        }
        if (!allowed) {
            writeError(response, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN",
                "Permission denied: " + permission.value());
            return false;
        }
        if (requiresStepUp(handlerMethod, permission) && !identity.isMfaAuthenticated()) {
            writeError(response, HttpServletResponse.SC_FORBIDDEN, "STEP_UP_REQUIRED",
                "High-risk operation requires MFA/step-up authentication: " + permission.value());
            return false;
        }
        return true;
    }

    private boolean requiresStepUp(HandlerMethod handlerMethod, RequirePermission permission) {
        RequireStepUp stepUp = AnnotatedElementUtils.findMergedAnnotation(
            handlerMethod.getMethod(), RequireStepUp.class);
        if (stepUp == null) {
            stepUp = AnnotatedElementUtils.findMergedAnnotation(
                handlerMethod.getBeanType(), RequireStepUp.class);
        }
        return stepUp != null || PermissionCatalog.requiresStepUp(permission.value());
    }

    private boolean isFailClosedRuntimeController(HandlerMethod handlerMethod, HttpServletRequest request) {
        if (request.getRequestURI() != null
                && request.getRequestURI().matches("^/api/v1/payments/[^/]+/callback$")) {
            return false;
        }
        String pkg = handlerMethod.getBeanType().getPackageName();
        return pkg.startsWith("com.deepcommerce.apps.commerce")
            || pkg.startsWith("com.deepcommerce.cart.adapter.web")
            || pkg.startsWith("com.deepcommerce.payment.adapter.web");
    }

    private static void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(MAPPER.writeValueAsString(Result.error(code, message, TraceContext.getOrCreate())));
    }
}
