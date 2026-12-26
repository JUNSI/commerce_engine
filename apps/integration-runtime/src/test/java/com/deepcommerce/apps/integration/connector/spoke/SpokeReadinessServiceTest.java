package com.deepcommerce.apps.integration.connector.spoke;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Covers the four spoke states (disabled / simulated / live-unconfigured / live-configured)
 * plus normalization and credential-reference rules. No Spring context required.
 */
class SpokeReadinessServiceTest {

    private static final Set<String> ROW_KEYS =
        Set.of("key", "mode", "enabled", "endpointConfigured", "credentialConfigured", "failClosed");

    private SpokeReadinessService serviceWithOms(String mode, String endpoint, String credentialRef) {
        SpokeReadinessService service = new SpokeReadinessService();
        ReflectionTestUtils.setField(service, "omsMode", mode);
        ReflectionTestUtils.setField(service, "omsEndpoint", endpoint);
        ReflectionTestUtils.setField(service, "omsCredentialRef", credentialRef);
        ReflectionTestUtils.setField(service, "omsTransportWired", true);
        return service;
    }

    private Map<String, Object> omsRow(SpokeReadinessService service) {
        return service.readiness().stream()
            .filter(row -> "oms".equals(row.get("key")))
            .findFirst()
            .orElseThrow();
    }

    private void setDefaults(SpokeReadinessService service) {
        ReflectionTestUtils.setField(service, "omsMode", "simulated");
        ReflectionTestUtils.setField(service, "crmMode", "simulated");
        ReflectionTestUtils.setField(service, "ocpMode", "disabled");
        ReflectionTestUtils.setField(service, "carrierMode", "simulated");
        ReflectionTestUtils.setField(service, "fapiaoMode", "disabled");
        ReflectionTestUtils.setField(service, "marketplace2Mode", "disabled");
        ReflectionTestUtils.setField(service, "antifraudMode", "simulated");
    }

    @Test
    void readinessListsAllSixSpokesWithContractDefaults() {
        SpokeReadinessService service = new SpokeReadinessService();
        setDefaults(service);

        List<Map<String, Object>> rows = service.readiness();
        assertEquals(List.of("oms", "crm", "ocp", "carrier", "fapiao", "marketplace2", "antifraud"),
            rows.stream().map(row -> row.get("key")).toList());
        assertEquals(List.of("simulated", "simulated", "disabled", "simulated", "disabled", "disabled", "simulated"),
            rows.stream().map(row -> row.get("mode")).toList());
        for (Map<String, Object> row : rows) {
            assertEquals(ROW_KEYS, row.keySet());
            assertEquals(!"disabled".equals(row.get("mode")), row.get("enabled"));
            assertEquals(false, row.get("endpointConfigured"));
            assertEquals(false, row.get("credentialConfigured"));
            assertEquals(false, row.get("failClosed"));
        }
    }

    @Test
    void disabledSpokeIsNotEnabledAndNeverFailClosed() {
        Map<String, Object> row = omsRow(serviceWithOms("disabled", "", ""));
        assertEquals("disabled", row.get("mode"));
        assertEquals(false, row.get("enabled"));
        assertEquals(false, row.get("endpointConfigured"));
        assertEquals(false, row.get("credentialConfigured"));
        assertEquals(false, row.get("failClosed"));
    }

    @Test
    void simulatedSpokeIsEnabledWithoutLiveConfiguration() {
        Map<String, Object> row = omsRow(serviceWithOms("simulated", "", ""));
        assertEquals("simulated", row.get("mode"));
        assertEquals(true, row.get("enabled"));
        assertEquals(false, row.get("endpointConfigured"));
        assertEquals(false, row.get("credentialConfigured"));
        assertEquals(false, row.get("failClosed"));
    }

    @Test
    void liveWithoutEndpointOrCredentialIsFailClosed() {
        Map<String, Object> row = omsRow(serviceWithOms("live", "", ""));
        assertEquals("live", row.get("mode"));
        assertEquals(true, row.get("enabled"));
        assertEquals(false, row.get("endpointConfigured"));
        assertEquals(false, row.get("credentialConfigured"));
        assertEquals(true, row.get("failClosed"));
    }

    @Test
    void liveWithEndpointOnlyIsStillFailClosed() {
        Map<String, Object> row = omsRow(serviceWithOms("live", "https://oms.example.com/api", ""));
        assertEquals(true, row.get("endpointConfigured"));
        assertEquals(false, row.get("credentialConfigured"));
        assertEquals(true, row.get("failClosed"));
    }

    @Test
    void liveWithCredentialOnlyIsStillFailClosed() {
        Map<String, Object> row = omsRow(serviceWithOms("live", "", "env:OMS_TOKEN"));
        assertEquals(false, row.get("endpointConfigured"));
        assertEquals(true, row.get("credentialConfigured"));
        assertEquals(true, row.get("failClosed"));
    }

    @Test
    void liveFullyConfiguredIsReady() {
        Map<String, Object> row =
            omsRow(serviceWithOms("live", "https://oms.example.com/api", "env:OMS_TOKEN"));
        assertEquals("live", row.get("mode"));
        assertEquals(true, row.get("enabled"));
        assertEquals(true, row.get("endpointConfigured"));
        assertEquals(true, row.get("credentialConfigured"));
        assertEquals(false, row.get("failClosed"));
    }

    @Test
    void liveFullyConfiguredButTransportNotWiredIsFailClosed() {
        SpokeReadinessService service = serviceWithOms("live", "https://oms.example.com/api", "env:OMS_TOKEN");
        ReflectionTestUtils.setField(service, "omsTransportWired", false);
        Map<String, Object> row = omsRow(service);
        assertEquals("live", row.get("mode"));
        assertEquals(true, row.get("endpointConfigured"));
        assertEquals(true, row.get("credentialConfigured"));
        assertEquals(true, row.get("failClosed"));
    }

    @Test
    void credentialReferenceMustUseEnvConfigOrSecretPrefix() {
        Map<String, Object> plain =
            omsRow(serviceWithOms("live", "https://oms.example.com/api", "plain-token-value"));
        assertEquals(false, plain.get("credentialConfigured"));
        assertEquals(true, plain.get("failClosed"));

        for (String ref : List.of("env:OMS_TOKEN", "config:oms.token", "secret:oms/token")) {
            Map<String, Object> row = omsRow(serviceWithOms("live", "https://oms.example.com/api", ref));
            assertEquals(true, row.get("credentialConfigured"), "ref=" + ref);
            assertEquals(false, row.get("failClosed"), "ref=" + ref);
        }
    }

    @Test
    void blankEndpointAndCredentialAreNotConfigured() {
        Map<String, Object> row = omsRow(serviceWithOms("live", "   ", "   "));
        assertEquals(false, row.get("endpointConfigured"));
        assertEquals(false, row.get("credentialConfigured"));
        assertEquals(true, row.get("failClosed"));
    }

    @Test
    void modeIsTrimmedAndLowercased() {
        Map<String, Object> live =
            omsRow(serviceWithOms(" LIVE ", "https://oms.example.com/api", "env:OMS_TOKEN"));
        assertEquals("live", live.get("mode"));
        assertEquals(false, live.get("failClosed"));

        Map<String, Object> simulated = omsRow(serviceWithOms("SIMULATED", null, null));
        assertEquals("simulated", simulated.get("mode"));
        assertEquals(true, simulated.get("enabled"));
        assertEquals(false, simulated.get("failClosed"));
    }

    @Test
    void unrecognizedModeFallsBackToDisabledFailSafe() {
        Map<String, Object> row = omsRow(serviceWithOms("bogus", "https://oms.example.com/api", "env:OMS_TOKEN"));
        assertEquals("disabled", row.get("mode"));
        assertEquals(false, row.get("enabled"));
        assertEquals(false, row.get("failClosed"));
    }

    @Test
    void missingModeIsTreatedAsDisabled() {
        Map<String, Object> row = omsRow(serviceWithOms(null, null, null));
        assertEquals("disabled", row.get("mode"));
        assertEquals(false, row.get("enabled"));
        assertEquals(false, row.get("failClosed"));
    }

    @Test
    void settingsLookupNormalizesKeyAndRejectsUnknownSpokes() {
        SpokeReadinessService service = serviceWithOms("simulated", "", "");
        assertEquals("oms", service.settings("OMS").key());
        assertEquals("oms", service.settings(" oms ").key());

        DcException error = assertThrows(DcException.class, () -> service.settings("unknown-spoke"));
        assertEquals(DcErrorCode.INVALID_REQUEST, error.getErrorCode());
    }

    @Test
    void liveFailClosedOmsDoesNotAffectOtherSpokes() {
        SpokeReadinessService service = serviceWithOms("live", "", "");
        setDefaultsExceptOms(service);
        for (Map<String, Object> row : service.readiness()) {
            if ("oms".equals(row.get("key"))) {
                assertEquals(true, row.get("failClosed"));
            } else {
                assertEquals(false, row.get("failClosed"), "spoke=" + row.get("key"));
            }
        }
    }

    private void setDefaultsExceptOms(SpokeReadinessService service) {
        ReflectionTestUtils.setField(service, "crmMode", "simulated");
        ReflectionTestUtils.setField(service, "ocpMode", "disabled");
        ReflectionTestUtils.setField(service, "carrierMode", "simulated");
        ReflectionTestUtils.setField(service, "fapiaoMode", "disabled");
        ReflectionTestUtils.setField(service, "marketplace2Mode", "disabled");
        ReflectionTestUtils.setField(service, "antifraudMode", "simulated");
    }
}
