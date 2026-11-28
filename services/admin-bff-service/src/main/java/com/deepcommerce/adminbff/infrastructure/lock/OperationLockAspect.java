package com.deepcommerce.adminbff.infrastructure.lock;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Map;

@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class OperationLockAspect {
    private final OperationLockService lockService;

    @Around("@annotation(org.springframework.web.bind.annotation.PostMapping) || " +
            "@annotation(org.springframework.web.bind.annotation.PutMapping) || " +
            "@annotation(org.springframework.web.bind.annotation.DeleteMapping)")
    public Object lockAround(ProceedingJoinPoint joinPoint) throws Throwable {
        String methodName = joinPoint.getSignature().getName();
        Object[] args = joinPoint.getArgs();

        String resourceType = detectResourceType(methodName);
        String resourceId = detectResourceId(args);
        String operator = getOperator();

        if (resourceType != null && resourceId != null) {
            if (lockService.isLocked(resourceType, resourceId)) {
                String owner = lockService.getLockOwner(resourceType, resourceId);
                if (!operator.equals(owner)) {
                    log.warn("Operation lock conflict: resource={}/{} locked by {} attempted by {}",
                            resourceType, resourceId, owner, operator);
                    throw new DcException(DcErrorCode.CONFLICT,
                            "Resource " + resourceType + "/" + resourceId + " is locked by " + owner);
                }
            }
            lockService.tryLock(resourceType, resourceId, operator, Duration.ofMinutes(5));
        }

        try {
            return joinPoint.proceed();
        } finally {
            if (resourceType != null && resourceId != null) {
                lockService.unlock(resourceType, resourceId);
            }
        }
    }

    private String detectResourceType(String methodName) {
        if (methodName.contains("Order")) return "ORDER";
        if (methodName.contains("Payment")) return "PAYMENT";
        if (methodName.contains("Inventory")) return "INVENTORY";
        if (methodName.contains("Customer")) return "CUSTOMER";
        if (methodName.contains("Sku")) return "SKU";
        return null;
    }

    private String detectResourceId(Object[] args) {
        for (Object arg : args) {
            if (arg instanceof Long id) return id.toString();
            if (arg instanceof String s && !s.isBlank() && s.length() < 64) return s;
        }
        return null;
    }

    private String getOperator() {
        UserContext ctx = UserContext.get();
        if (ctx != null && ctx.getUserId() != null) {
            return ctx.getUserId();
        }
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            String user = attrs.getRequest().getHeader("X-Admin-User");
            return user != null ? user : "system";
        }
        return "system";
    }
}
