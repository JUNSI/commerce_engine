package com.deepcommerce.adminbff.infrastructure.mask;

import com.deepcommerce.platform.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class PiiMaskingAspect {
    private final PiiMasker piiMasker;

    @Around("@within(org.springframework.web.bind.annotation.RestController)")
    public Object maskPiiInResponse(ProceedingJoinPoint joinPoint) throws Throwable {
        Object result = joinPoint.proceed();
        if (result instanceof Result<?> res && res.getData() != null) {
            Object masked = piiMasker.maskRecursive(res.getData());
            return Result.ok(masked, res.getTraceId());
        }
        return result;
    }
}
