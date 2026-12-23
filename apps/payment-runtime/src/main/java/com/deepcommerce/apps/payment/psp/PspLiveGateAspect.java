package com.deepcommerce.apps.payment.psp;

import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Applies {@link PspLiveGate} at the head of the payment creation/initiation entry
 * points owned by the embedded payment domain. Runs before transaction advice so a
 * live-mode refusal never opens a ledger transaction.
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class PspLiveGateAspect {

    private final PspLiveGate pspLiveGate;

    @Around("execution(* com.deepcommerce.payment.application.service.PaymentIntentService.createIntent(..)) || "
        + "execution(* com.deepcommerce.payment.application.service.PaymentIntentService.createAttempt(..)) || "
        + "execution(* com.deepcommerce.payment.application.service.PaymentService.createPayment(..)) || "
        + "execution(* com.deepcommerce.payment.application.service.PaymentService.initiatePayment(..))")
    public Object gatePspEntryPoints(ProceedingJoinPoint joinPoint) throws Throwable {
        pspLiveGate.requireUsable(joinPoint.getSignature().toShortString());
        return joinPoint.proceed();
    }
}
