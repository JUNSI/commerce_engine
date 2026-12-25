package com.deepcommerce.apps.payment.psp;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R1.2 PSP live gate: simulated passes through untouched; live without endpoint or
 * credential reference fails closed with DEPENDENCY_UNAVAILABLE.
 */
class PspLiveGateTest {

    private PspLiveGate gate(String mode, String endpoint, String credentialRef) {
        PspLiveGate gate = new PspLiveGate();
        ReflectionTestUtils.setField(gate, "mode", mode);
        ReflectionTestUtils.setField(gate, "endpoint", endpoint);
        ReflectionTestUtils.setField(gate, "credentialRef", credentialRef);
        return gate;
    }

    @Test
    void simulatedModePassesThroughWithoutConfiguration() {
        assertDoesNotThrow(() -> gate("simulated", "", "").requireUsable("createIntent"));
        assertDoesNotThrow(() -> gate("SIMULATED", null, null).requireUsable("createAttempt"));
    }

    @Test
    void missingModeDefaultsToSimulatedPath() {
        assertDoesNotThrow(() -> gate(null, "", "").requireUsable("createIntent"));
        assertDoesNotThrow(() -> gate("  ", "", "").requireUsable("initiatePayment"));
    }

    @Test
    void liveModeWithoutEndpointAndCredentialFailsClosed() {
        DcException error = assertThrows(DcException.class,
            () -> gate("live", "", "").requireUsable("createIntent"));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        assertTrue(error.getMessage().contains("ce.spokes.psp.endpoint"));
        assertTrue(error.getMessage().contains("ce.spokes.psp.credential-ref"));
    }

    @Test
    void liveModeWithPartialConfigurationStillFailsClosed() {
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, assertThrows(DcException.class,
            () -> gate("live", "https://psp.example.invalid/gateway", "").requireUsable("createIntent")).getErrorCode());
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, assertThrows(DcException.class,
            () -> gate("live", "", "env:CE_PSP_TOKEN").requireUsable("createPayment")).getErrorCode());
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, assertThrows(DcException.class,
            () -> gate("LIVE", "  ", "env:CE_PSP_TOKEN").requireUsable("initiatePayment")).getErrorCode());
    }

    @Test
    void liveModeWithoutWiredTransportStillFailsClosed() {
        DcException error = assertThrows(DcException.class,
            () -> gate("live", "https://psp.example.invalid/gateway", "env:CE_PSP_TOKEN")
                .requireUsable("createAttempt"));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        assertTrue(error.getMessage().contains("transport"));
    }

    @Test
    void liveModeWithWiredTransportPassesGate() {
        PspLiveGate gate = gate("live", "https://psp.example.invalid/gateway", "env:CE_PSP_TOKEN");
        ReflectionTestUtils.setField(gate, "transportWired", true);
        assertDoesNotThrow(() -> gate.requireUsable("createAttempt"));
    }
}
