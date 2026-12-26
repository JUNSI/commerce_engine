package com.deepcommerce.apps.payment.psp;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The PSP gate aspect must refuse before the payment entry point body runs in live
 * mode, and must proceed untouched in simulated mode.
 */
class PspLiveGateAspectTest {

    private ProceedingJoinPoint joinPoint() {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        Signature signature = mock(Signature.class);
        when(signature.toShortString()).thenReturn("PaymentIntentService.createIntent(..)");
        when(joinPoint.getSignature()).thenReturn(signature);
        return joinPoint;
    }

    @Test
    void simulatedModeProceedsToExistingPaymentPath() throws Throwable {
        PspLiveGate gate = new PspLiveGate();
        ReflectionTestUtils.setField(gate, "mode", "simulated");
        PspLiveGateAspect aspect = new PspLiveGateAspect(gate);
        ProceedingJoinPoint joinPoint = joinPoint();
        Object expected = new Object();
        when(joinPoint.proceed()).thenReturn(expected);

        assertSame(expected, aspect.gatePspEntryPoints(joinPoint));
        verify(joinPoint).proceed();
    }

    @Test
    void liveUnconfiguredRefusesBeforeMethodBodyRuns() throws Throwable {
        PspLiveGate gate = new PspLiveGate();
        ReflectionTestUtils.setField(gate, "mode", "live");
        ReflectionTestUtils.setField(gate, "endpoint", "");
        ReflectionTestUtils.setField(gate, "credentialRef", "");
        PspLiveGateAspect aspect = new PspLiveGateAspect(gate);
        ProceedingJoinPoint joinPoint = joinPoint();

        DcException error = assertThrows(DcException.class, () -> aspect.gatePspEntryPoints(joinPoint));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        verify(joinPoint, never()).proceed();
    }
}
