package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R1.5 anti-fraud spoke gate: live mode without endpoint/credential fails closed with
 * DEPENDENCY_UNAVAILABLE; simulated mode keeps the existing simulator markers.
 */
class AntiFraudLiveGateTest {

    private final TransactionScope scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build();

    private RiskGateService service(String mode, String endpoint, String credentialRef) {
        RiskGateService service = new RiskGateService(new ObjectMapper());
        ReflectionTestUtils.setField(service, "antifraudMode", mode);
        ReflectionTestUtils.setField(service, "antifraudEndpoint", endpoint);
        ReflectionTestUtils.setField(service, "antifraudCredentialRef", credentialRef);
        ReflectionTestUtils.setField(service, "timeoutMs", 500L);
        return service;
    }

    private Order order() {
        Order order = new Order();
        order.setOrderNo("ORD-RISK-1");
        order.setCustomerId(1001L);
        order.setChannel("web");
        order.setCurrency("CNY");
        order.setTotalAmount(new BigDecimal("100.00"));
        return order;
    }

    @Test
    void liveModeWithoutEndpointAndCredentialFailsClosed() {
        RiskGateService service = service("live", "", "");
        DcException error = assertThrows(DcException.class,
            () -> service.assess(scope, order(), "QTE-1", List.of()));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        assertTrue(error.getMessage().contains("ce.spokes.antifraud.endpoint"));
        assertTrue(error.getMessage().contains("ce.spokes.antifraud.credential-ref"));
    }

    @Test
    void liveModeWithPartialConfigurationStillFailsClosed() {
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, assertThrows(DcException.class,
            () -> service("live", "https://risk.example.invalid/assess", "").assess(scope, order(), null, List.of()))
            .getErrorCode());
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, assertThrows(DcException.class,
            () -> service("LIVE", "", "env:CE_ANTIFRAUD_TOKEN").assess(scope, order(), null, List.of()))
            .getErrorCode());
    }

    @Test
    void liveModeWithUnresolvableCredentialFailsClosed() {
        RiskGateService service = service("live", "https://risk.example.invalid/assess",
            "env:CE_ANTIFRAUD_TOKEN_DEFINITELY_UNSET");
        DcException error = assertThrows(DcException.class,
            () -> service.assess(scope, order(), null, List.of()));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        assertTrue(error.getMessage().contains("could not be resolved"));
    }

    @Test
    void liveModeNeverFallsBackToSimulatorOnProviderFailure() {
        // Resolvable env reference + unreachable endpoint: real call fails -> RPC_ERROR, never PASS.
        RiskGateService service = service("live", "http://127.0.0.1:1/risk", "env:PATH");
        ReflectionTestUtils.setField(service, "simulatorAllowed", true);
        RiskGateService.Assessment assessment = service.assess(scope, order(), null, List.of());
        assertEquals(RiskGateService.RPC_ERROR, assessment.decision());
        assertEquals("HTTP_RISK", assessment.provider());
        assertFalse(assessment.simulated());
    }

    @Test
    void simulatedModeKeepsExistingSimulatorMarkers() {
        RiskGateService service = service("simulated", "", "");
        ReflectionTestUtils.setField(service, "simulatorAllowed", true);
        ReflectionTestUtils.setField(service, "simulatedDecision", "PASS");
        RiskGateService.Assessment assessment = service.assess(scope, order(), "QTE-1", List.of());
        assertEquals(RiskGateService.PASS, assessment.decision());
        assertEquals("TEST_RISK_SIMULATOR", assessment.provider());
        assertTrue(assessment.simulated());
    }

    @Test
    void simulatedModeWithoutSimulatorStaysRpcErrorNotPass() {
        RiskGateService service = service("simulated", "", "");
        ReflectionTestUtils.setField(service, "simulatorAllowed", false);
        RiskGateService.Assessment assessment = service.assess(scope, order(), null, List.of());
        assertEquals(RiskGateService.RPC_ERROR, assessment.decision());
        assertEquals("RISK_UNCONFIGURED", assessment.provider());
        assertFalse(assessment.simulated());
    }

    @Test
    void missingModeDefaultsToSimulatedPath() {
        RiskGateService service = service(null, "", "");
        ReflectionTestUtils.setField(service, "simulatorAllowed", true);
        RiskGateService.Assessment assessment = service.assess(scope, order(), null, List.of());
        assertEquals("TEST_RISK_SIMULATOR", assessment.provider());
        assertTrue(assessment.simulated());
    }
}
