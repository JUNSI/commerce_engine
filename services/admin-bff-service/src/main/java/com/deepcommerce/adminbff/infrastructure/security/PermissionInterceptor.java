package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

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

        RequirePermission reqPerm = AnnotatedElementUtils.findMergedAnnotation(hm.getMethod(), RequirePermission.class);
        if (reqPerm == null) {
            reqPerm = AnnotatedElementUtils.findMergedAnnotation(hm.getBeanType(), RequirePermission.class);
        }
        if (reqPerm == null || reqPerm.value().isBlank()) {
            log.warn("Permission not declared for protected admin handler {}.{}",
                    hm.getBeanType().getSimpleName(), hm.getMethod().getName());
            throw new DcException(DcErrorCode.FORBIDDEN, "Permission denied");
        }

        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null || ctx.getUserId().isBlank()) {
            log.warn("Permission denied: anonymous access to {} {} (required={})",
                    request.getMethod(), request.getRequestURI(), reqPerm.value());
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Authentication required");
        }

        // Review mode grants read-only sc:rol/usr/aud permissions temporarily
        if (ctx.isReviewMode() && ReviewModeService.REVIEW_PERMISSIONS.contains(reqPerm.value())) {
            return true;
        }

        if (!ctx.hasPermission(reqPerm.value())) {
            log.warn("Permission denied: user={} role={} attempted {} {} (required={})",
                    ctx.getUserId(), ctx.getRoles(), request.getMethod(), request.getRequestURI(), reqPerm.value());
            throw new DcException(DcErrorCode.FORBIDDEN, "Permission denied: " + reqPerm.value());
        }

        return true;
    }
}
