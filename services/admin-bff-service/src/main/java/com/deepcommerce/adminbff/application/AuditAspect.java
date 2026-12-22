package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.adapter.web.AuthController;
import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.trace.TraceContext;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Locale;
import java.util.Map;

@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class AuditAspect {
    private final AuditService auditService;
    private final SensitiveDataRedactor redactor;
    private final SiemAuditForwarder siemAuditForwarder;

    @Around("@within(org.springframework.web.bind.annotation.RestController) && " +
            "(@annotation(org.springframework.web.bind.annotation.PostMapping) || " +
            " @annotation(org.springframework.web.bind.annotation.PutMapping) || " +
            " @annotation(org.springframework.web.bind.annotation.DeleteMapping))")
    public Object auditAround(ProceedingJoinPoint joinPoint) throws Throwable {
        HttpServletRequest request = getRequest();
        String methodName = joinPoint.getSignature().getName();
        if (isAuthEndpoint(joinPoint, request)) {
            // Login/refresh/logout payloads and responses carry raw passwords and bearer tokens.
            return joinPoint.proceed();
        }
        Object[] args = joinPoint.getArgs();
        String beforeSnapshot = redactor.redactObject(args);

        Object result;
        try {
            result = joinPoint.proceed();
        } catch (Throwable t) {
            recordAudit(joinPoint, methodName, args, beforeSnapshot, null, t.getMessage());
            throw t;
        }

        String afterSnapshot = redactor.redactObject(result);
        recordAudit(joinPoint, methodName, args, beforeSnapshot, afterSnapshot, null);
        return result;
    }

    private boolean isAuthEndpoint(ProceedingJoinPoint joinPoint, HttpServletRequest request) {
        String path = request != null ? request.getRequestURI() : null;
        if (path != null && (path.startsWith("/admin/api/v1/auth/")
                || path.equals("/internal/audit/events"))) {
            return true;
        }
        if (joinPoint.getSignature() instanceof MethodSignature signature) {
            Class<?> declaring = signature.getDeclaringType();
            return declaring != null && (AuthController.class.isAssignableFrom(declaring)
                    || "AuthController".equals(declaring.getSimpleName()));
        }
        return false;
    }

    private void recordAudit(ProceedingJoinPoint joinPoint, String action, Object[] args, String before, String after, String error) {
        try {
            HttpServletRequest request = getRequest();
            AuditLog logEntry = new AuditLog();
            logEntry.setAction(action);
            logEntry.setEntityType(detectEntityType(joinPoint, action));
            logEntry.setEntityId(detectEntityId(args));
            logEntry.setBeforeSnapshot(truncate(redactor.redactSnapshot(before), 4000));
            logEntry.setAfterSnapshot(truncate(redactor.redactSnapshot(after), 4000));
            logEntry.setOperator(getOperator(request));
            logEntry.setOperatorId(getOperatorId());
            logEntry.setIpAddress(getClientIp(request));
            logEntry.setUserAgent(request != null ? request.getHeader("User-Agent") : null);
            logEntry.setRequestPath(request != null ? request.getRequestURI() : null);
            logEntry.setTraceId(TraceContext.getOrCreate());
            logEntry.setResult(error != null ? "FAIL" : "SUCCESS");
            UserContext auditCtx = UserContext.get();
            if (auditCtx != null) {
                logEntry.setTenantId(auditCtx.getTenantId());
                logEntry.setWorkspaceId(auditCtx.getWorkspaceId());
            }
            auditService.record(logEntry);
            UserContext ctx = UserContext.get();
            siemAuditForwarder.emit(
                ctx == null ? null : ctx.getTenantId(),
                logEntry.getOperator(),
                "ADMIN_MUTATION",
                logEntry.getEntityType(),
                logEntry.getEntityId(),
                error == null ? "SUCCESS" : "FAIL",
                action + (logEntry.getRequestPath() == null ? "" : " " + logEntry.getRequestPath()),
                logEntry.getTraceId());
        } catch (Exception e) {
            log.error("Audit recording failed: {}", e.getMessage());
        }
    }

    private String detectEntityType(ProceedingJoinPoint joinPoint, String action) {
        String controller = "";
        if (joinPoint.getSignature() instanceof MethodSignature signature && signature.getDeclaringType() != null) {
            controller = signature.getDeclaringType().getSimpleName();
        }
        String combined = (controller + " " + action).toLowerCase(Locale.ROOT);
        if (combined.contains("featureflag")) return "FEATURE_FLAG";
        if (combined.contains("configentry")) return "CONFIG_ENTRY";
        if (combined.contains("compliancerule") || combined.contains("compliance")) return "COMPLIANCE_RULE";
        if (combined.contains("referential")) return "REFERENTIAL";
        if (combined.contains("rolepermission") || combined.contains("assignpermission")
                || combined.contains("revokepermission")) return "ROLE_PERMISSION";
        if (combined.contains("reviewmode") || controller.contains("ReviewMode")) return "REVIEW_MODE";
        if (combined.contains("role")) return "ROLE";
        if (combined.contains("permission")) return "PERMISSION";
        if (combined.contains("approval")) return "APPROVAL";
        if (combined.contains("workitem") || combined.contains("work")) return "WORK_ITEM";
        if (combined.contains("return")) return "RETURN";
        if (combined.contains("refund")) return "REFUND";
        if (combined.contains("careticket") || combined.contains("after-sales")) return "CARE_TICKET";
        if (combined.contains("adapter") || combined.contains("crm")) return "ADAPTER";
        if (combined.contains("pendingevent")) return "PENDING_EVENT";
        if (combined.contains("saga")) return "SAGA";
        if (combined.contains("service") || combined.contains("dependencies") || combined.contains("registry")) return "SERVICE_REGISTRY";
        if (combined.contains("audit")) return "AUDIT_LOG";
        if (combined.contains("order")) return "ORDER";
        if (combined.contains("payment")) return "PAYMENT";
        if (combined.contains("inventory") || combined.contains("reservation")) return "INVENTORY";
        if (combined.contains("customer")) return "CUSTOMER";
        if (combined.contains("sku") || combined.contains("product")) return "SKU";
        if (combined.contains("store")) return "STORE";
        if (combined.contains("campaign")) return "CAMPAIGN";
        return "UNKNOWN";
    }

    private String detectEntityId(Object[] args) {
        for (Object arg : args) {
            if (arg instanceof Long || arg instanceof String) {
                return arg.toString();
            }
            if (arg instanceof Map<?, ?> map && map.containsKey("id")) {
                return map.get("id").toString();
            }
        }
        return "-";
    }

    private String getOperator(HttpServletRequest request) {
        if (request == null) return "system";
        String user = request.getHeader("X-Admin-User");
        if (user != null) return user;
        UserContext ctx = UserContext.get();
        return ctx != null && ctx.getUsername() != null ? ctx.getUsername() : "anonymous";
    }

    private String getOperatorId() {
        UserContext ctx = UserContext.get();
        return ctx != null ? ctx.getUserId() : null;
    }

    private String getClientIp(HttpServletRequest request) {
        if (request == null) return null;
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty()) {
            ip = request.getRemoteAddr();
        }
        return ip.split(",")[0].trim();
    }

    private HttpServletRequest getRequest() {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        return attrs != null ? attrs.getRequest() : null;
    }

    private String truncate(String s, int maxLen) {
        if (s == null) return null;
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }
}
