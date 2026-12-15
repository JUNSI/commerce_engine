package com.deepcommerce.adminbff.infrastructure.lock;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;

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
        if (resourceType == null || resourceId == null) {
            return joinPoint.proceed();
        }
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null || ctx.getUserId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verified identity required");
        }
        try (var lease = lockService.tryLock(resourceType, resourceId, Duration.ofMinutes(5))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Resource is locked"))) {
            return joinPoint.proceed();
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
}
