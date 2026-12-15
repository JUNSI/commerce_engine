package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;

@Slf4j
@Aspect
// Record the outcome after the controller transaction has committed or rolled back.
@Order(Ordered.LOWEST_PRECEDENCE - 1)
@Component
@RequiredArgsConstructor
public class AuditAspect {
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    @Around("@within(org.springframework.web.bind.annotation.RestController) && " +
            "(@annotation(org.springframework.web.bind.annotation.PostMapping) || " +
            " @annotation(org.springframework.web.bind.annotation.PutMapping) || " +
            " @annotation(org.springframework.web.bind.annotation.DeleteMapping))")
    public Object auditAround(ProceedingJoinPoint joinPoint) throws Throwable {
        String methodName = joinPoint.getSignature().getName();
        String controller = joinPoint.getSignature().getDeclaringType().getSimpleName();
        if ("AdapterProxyController".equals(controller) || "CrmProxyController".equals(controller)) {
            return auditAdapter(joinPoint, methodName);
        }
        Object[] args = joinPoint.getArgs();
        String beforeSnapshot = snapshot(args);

        Object result;
        try {
            result = joinPoint.proceed();
        } catch (Throwable t) {
            recordAudit(methodName, args, beforeSnapshot, null, "FAIL");
            throw t;
        }

        String afterSnapshot = snapshot(result);
        recordAudit(methodName, args, beforeSnapshot, afterSnapshot, null);
        return result;
    }

    // Proxy requests and results may contain credentials, customer data and upstream diagnostics.
    // Never serialize them, even as a fallback when the upstream call fails.
    private Object auditAdapter(ProceedingJoinPoint invocation, String action) throws Throwable {
        boolean completed = false;
        try {
            Object result = invocation.proceed();
            completed = true;
            return result;
        } finally {
            try {
                var entry = new AuditLog();
                entry.setAction(action);
                entry.setEntityType("ADAPTER");
                entry.setEntityId("-");
                entry.setOperator(getOperator());
                entry.setOperatorId(getOperatorId());
                var request = getRequest();
                if (request != null) {
                    Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                    if (route instanceof String pattern) entry.setRequestPath(pattern);
                }
                String trace = TraceContext.getOrCreate();
                if (trace.matches("[0-9a-fA-F]{32}")) entry.setTraceId(trace);
                // A returned handler result does not prove that a remote operation succeeded.
                entry.setResult(completed ? "RETURNED" : "FAIL");
                auditService.record(entry);
            } catch (RuntimeException failure) {
                log.error("Adapter audit recording failed ({})", failure.getClass().getSimpleName());
            }
        }
    }

    @SneakyThrows
    private String snapshot(Object obj) {
        if (obj == null) return null;
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return obj.toString();
        }
    }

    private void recordAudit(String action, Object[] args, String before, String after, String error) {
        try {
            HttpServletRequest request = getRequest();
            AuditLog logEntry = new AuditLog();
            logEntry.setAction(action);
            logEntry.setEntityType(detectEntityType(action));
            logEntry.setEntityId(detectEntityId(args));
            logEntry.setBeforeSnapshot(truncate(before, 4000));
            logEntry.setAfterSnapshot(truncate(after, 4000));
            logEntry.setOperator(getOperator());
            logEntry.setOperatorId(getOperatorId());
            logEntry.setIpAddress(getClientIp(request));
            logEntry.setUserAgent(request != null ? request.getHeader("User-Agent") : null);
            logEntry.setRequestPath(request != null ? request.getRequestURI() : null);
            logEntry.setTraceId(TraceContext.getOrCreate());
            logEntry.setResult(error != null ? "FAIL" : "SUCCESS");
            auditService.record(logEntry);
        } catch (Exception e) {
            log.error("Audit recording failed: {}", e.getMessage());
        }
    }

    private String detectEntityType(String action) {
        if (action.contains("Order")) return "ORDER";
        if (action.contains("Payment")) return "PAYMENT";
        if (action.contains("Inventory")) return "INVENTORY";
        if (action.contains("Customer")) return "CUSTOMER";
        if (action.contains("Sku")) return "SKU";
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

    private String getOperator() {
        UserContext ctx = UserContext.get();
        if (ctx == null) return "anonymous";
        return ctx.getUsername() != null && !ctx.getUsername().isBlank() ? ctx.getUsername() : ctx.getUserId();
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
