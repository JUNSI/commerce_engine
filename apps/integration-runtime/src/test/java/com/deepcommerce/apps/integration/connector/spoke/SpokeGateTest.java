package com.deepcommerce.apps.integration.connector.spoke;

import com.deepcommerce.apps.integration.connector.ConnectorInstanceRepository;
import com.deepcommerce.apps.integration.connector.ConnectorRepository;
import com.deepcommerce.apps.integration.connector.IntegrationGovernanceService;
import com.deepcommerce.apps.integration.connector.MaisonConnectorBindingRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Fail-closed live gate semantics: disabled/simulated pass through, live without
 * endpoint/credential is rejected with DEPENDENCY_UNAVAILABLE (mapped to HTTP 503 by
 * IntegrationGovernanceController#errorResponse), live fully configured passes.
 * Also verifies the gate runs at the very start of the guarded governance methods.
 */
@ExtendWith(MockitoExtension.class)
class SpokeGateTest {

    @Mock SpokeReadinessService readinessService;
    @Mock ConnectorRepository connectorRepository;
    @Mock ConnectorInstanceRepository instanceRepository;
    @Mock MaisonConnectorBindingRepository bindingRepository;

    SpokeGate gate;

    @BeforeEach
    void setUp() {
        gate = new SpokeGate(readinessService);
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private void stubOms(String mode, String endpoint, String credentialRef) {
        when(readinessService.settings("oms"))
            .thenReturn(new SpokeReadinessService.SpokeSettings("oms", mode, endpoint, credentialRef, true));
    }

    @Test
    void disabledSpokePassesThrough() {
        stubOms("disabled", null, null);
        assertDoesNotThrow(() -> gate.requireLive("oms"));
        verify(readinessService).settings("oms");
    }

    @Test
    void simulatedSpokePassesThroughKeepingExistingSimulationPath() {
        stubOms("simulated", null, null);
        assertDoesNotThrow(() -> gate.requireLive("oms"));
    }

    @Test
    void liveWithoutConfigurationFailsClosedWith503Semantics() {
        stubOms("live", null, null);
        DcException error = assertThrows(DcException.class, () -> gate.requireLive("oms"));
        // DEPENDENCY_UNAVAILABLE is mapped to HTTP 503 by the governance controller.
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        assertTrue(error.getMessage().contains("live"));
        assertTrue(error.getMessage().contains("fail-closed"));
        assertTrue(error.getMessage().contains("endpoint"));
        assertTrue(error.getMessage().contains("credential"));
    }

    @Test
    void liveMissingEndpointFailsClosed() {
        stubOms("live", null, "env:OMS_TOKEN");
        DcException error = assertThrows(DcException.class, () -> gate.requireLive("oms"));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        assertTrue(error.getMessage().contains("endpoint"));
    }

    @Test
    void liveMissingCredentialFailsClosed() {
        stubOms("live", "https://oms.example.com/api", null);
        DcException error = assertThrows(DcException.class, () -> gate.requireLive("oms"));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        assertTrue(error.getMessage().contains("credential"));
    }

    @Test
    void liveFullyConfiguredPasses() {
        stubOms("live", "https://oms.example.com/api", "env:OMS_TOKEN");
        assertDoesNotThrow(() -> gate.requireLive("oms"));
    }

    @Test
    void unknownSpokeKeyIsRejectedNotSilentlyPassed() {
        when(readinessService.settings("unknown-spoke"))
            .thenThrow(new DcException(DcErrorCode.INVALID_REQUEST, "Unknown spoke key: unknown-spoke"));
        DcException error = assertThrows(DcException.class, () -> gate.requireLive("unknown-spoke"));
        assertEquals(DcErrorCode.INVALID_REQUEST, error.getErrorCode());
    }

    // --- Wiring: the gate must run before any repository/scope work in guarded methods ---

    private IntegrationGovernanceService governanceWithLiveUnconfiguredOms() {
        SpokeReadinessService readiness = new SpokeReadinessService();
        ReflectionTestUtils.setField(readiness, "omsMode", "live");
        return new IntegrationGovernanceService(connectorRepository, instanceRepository, bindingRepository,
            new SpokeGate(readiness), new org.springframework.mock.env.MockEnvironment());
    }

    @Test
    void switchOmsFailsClosedBeforeAnyRepositoryOrScopeAccess() {
        IntegrationGovernanceService service = governanceWithLiveUnconfiguredOms();
        DcException error = assertThrows(DcException.class,
            () -> service.switchOms("oms-baison", "switch reason", "actor", null, null, false));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        verifyNoInteractions(connectorRepository, instanceRepository, bindingRepository);
    }

    @Test
    void probeConnectorFailsClosedBeforeAnyRepositoryOrScopeAccess() {
        IntegrationGovernanceService service = governanceWithLiveUnconfiguredOms();
        DcException error = assertThrows(DcException.class,
            () -> service.probeConnector("oms-baison", null, null));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        verifyNoInteractions(connectorRepository, instanceRepository, bindingRepository);
    }

    @Test
    void probeAllFailsClosedBeforeAnyRepositoryOrScopeAccess() {
        IntegrationGovernanceService service = governanceWithLiveUnconfiguredOms();
        DcException error = assertThrows(DcException.class, () -> service.probeAll(null));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        verifyNoInteractions(connectorRepository, instanceRepository, bindingRepository);
    }

    @Test
    void queryAvailabilityFailsClosedBeforeAnyRepositoryOrScopeAccess() {
        IntegrationGovernanceService service = governanceWithLiveUnconfiguredOms();
        DcException error = assertThrows(DcException.class,
            () -> service.queryAvailability(Map.of("sku", "SKU-1")));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        verifyNoInteractions(connectorRepository, instanceRepository, bindingRepository);
    }

    @Test
    void liveConfiguredButTransportNotWiredFailsClosed() {
        SpokeReadinessService readiness = new SpokeReadinessService();
        ReflectionTestUtils.setField(readiness, "omsMode", "live");
        ReflectionTestUtils.setField(readiness, "omsEndpoint", "https://oms.example.com/api");
        ReflectionTestUtils.setField(readiness, "omsCredentialRef", "env:OMS_TOKEN");
        ReflectionTestUtils.setField(readiness, "omsTransportWired", false);
        DcException error = assertThrows(DcException.class, () -> new SpokeGate(readiness).requireLive("oms"));
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, error.getErrorCode());
        assertTrue(error.getMessage().contains("transport-wired"));
    }

    @Test
    void liveConfiguredAndTransportWiredPassesGate() {
        SpokeReadinessService readiness = new SpokeReadinessService();
        ReflectionTestUtils.setField(readiness, "omsMode", "live");
        ReflectionTestUtils.setField(readiness, "omsEndpoint", "https://oms.example.com/api");
        ReflectionTestUtils.setField(readiness, "omsCredentialRef", "env:OMS_TOKEN");
        ReflectionTestUtils.setField(readiness, "omsTransportWired", true);
        assertDoesNotThrow(() -> new SpokeGate(readiness).requireLive("oms"));
    }

    @Test
    void simulatedOmsLeavesExistingAvailabilityLogicIntact() {
        SpokeReadinessService readiness = new SpokeReadinessService();
        ReflectionTestUtils.setField(readiness, "omsMode", "simulated");
        IntegrationGovernanceService service = new IntegrationGovernanceService(
            connectorRepository, instanceRepository, bindingRepository, new SpokeGate(readiness),
            new org.springframework.mock.env.MockEnvironment());
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());

        // Gate passes; the pre-existing "no OMS binding" validation is reached unchanged.
        DcException error = assertThrows(DcException.class,
            () -> service.queryAvailability(Map.of("sku", "SKU-1")));
        assertEquals(DcErrorCode.INVALID_REQUEST, error.getErrorCode());
        assertTrue(error.getMessage().contains("No OMS adapter bound"));
    }
}
