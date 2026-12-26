package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.PermissionCatalog;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.security.permission.RequireStepUp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/**
 * Enforces @RequirePermission endpoint-level authorization.
 * Returns 403 for unauthorized requests and logs audit event.
 */
@Slf4j
@Component
public class PermissionInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }

        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null) {
            log.warn("Permission denied: anonymous access to {} {}",
                    request.getMethod(), request.getRequestURI());
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        }

        RequirePermission reqPerm = AnnotatedElementUtils.findMergedAnnotation(hm.getMethod(), RequirePermission.class);
        if (reqPerm == null) {
            reqPerm = AnnotatedElementUtils.findMergedAnnotation(hm.getBeanType(), RequirePermission.class);
        }
        if (reqPerm == null) {
            // Fail closed for real controllers: every admin-bff endpoint must declare its permission.
            // Plain (non-controller) handlers are allowed so framework/test handlers remain unaffected.
            if (AnnotatedElementUtils.hasAnnotation(hm.getBeanType(), RestController.class)) {
                log.error("Permission denied: endpoint {}#{} is missing @RequirePermission",
                        hm.getBeanType().getSimpleName(), hm.getMethod().getName());
                throw new DcException(DcErrorCode.FORBIDDEN,
                        "Endpoint is not authorized by a @RequirePermission declaration");
            }
            return true;
        }

        // Review mode grants read-only sc:role/usr/aud view permissions temporarily.
        if (ctx.isReviewMode() && isReadMethod(request.getMethod()) && isReviewModePermission(reqPerm.value())) {
            return true;
        }

        if (!ctx.hasPermission(reqPerm.value())) {
            log.warn("Permission denied: user={} role={} attempted {} {} (required={})",
                    ctx.getUserId(), ctx.getRoles(), request.getMethod(), request.getRequestURI(), reqPerm.value());
            throw new DcException(DcErrorCode.FORBIDDEN, "Permission denied: " + reqPerm.value());
        }
        RequireStepUp explicitStepUp = AnnotatedElementUtils.findMergedAnnotation(hm.getMethod(), RequireStepUp.class);
        if (explicitStepUp == null) {
            explicitStepUp = AnnotatedElementUtils.findMergedAnnotation(hm.getBeanType(), RequireStepUp.class);
        }
        if ((explicitStepUp != null || PermissionCatalog.requiresStepUp(reqPerm.value()))
                && !ctx.isMfaAuthenticated()) {
            log.warn("Step-up denied: user={} role={} attempted high-risk {} {} without MFA",
                    ctx.getUserId(), ctx.getRoles(), request.getMethod(), request.getRequestURI());
            throw new DcException(DcErrorCode.FORBIDDEN,
                    "STEP_UP_REQUIRED: High-risk operation requires MFA/step-up authentication");
        }
        return true;
    }

    private static final Set<String> REVIEW_MODE_PERMISSIONS = Set.of(
            "sc:role:view", "sc:user:view", "sc:audit:view");

    private boolean isReadMethod(String method) {
        return method == null || "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method);
    }

    private boolean isReviewModePermission(String perm) {
        if (perm == null) return false;
        // Never expand review mode to edit/export/write permissions, even if comma/OR expressions are used.
        for (String candidate : perm.split("\\|")) {
            if (REVIEW_MODE_PERMISSIONS.contains(candidate.trim())) {
                return true;
            }
        }
        return false;
    }
}
