package com.deepcommerce.apps.integration.connector;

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

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IntegrationConfigServiceTest {

    @Mock ConnectorRepository connectorRepository;
    @Mock ConnectorInstanceRepository instanceRepository;
    @Mock IntegrationAuditBridge auditBridge;

    IntegrationConfigService service;

    @BeforeEach
    void setUp() {
        service = new IntegrationConfigService(connectorRepository, instanceRepository);
        ReflectionTestUtils.setField(service, "auditBridge", auditBridge);
        ReflectionTestUtils.setField(service, "configApplyEnabled", true);
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        lenient().when(connectorRepository.findById(any())).thenReturn(Optional.empty());
        lenient().when(instanceRepository.findById(any())).thenReturn(Optional.empty());
        lenient().when(connectorRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(instanceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private Map<String, Object> validPayload() {
        Map<String, Object> instance = new java.util.LinkedHashMap<>();
        instance.put("id", "oms-live-prod");
        instance.put("environment", "prod");
        instance.put("endpoint", "https://oms.example.test");
        instance.put("provider", "GENERIC");
        instance.put("mappingProfile", "BAISON_V1");
        instance.put("authMode", "BEARER");
        instance.put("credentialRef", "env:OMS_TOKEN");
        Map<String, Object> connector = new java.util.LinkedHashMap<>();
        connector.put("id", "oms-live");
        connector.put("name", "OMS Live");
        connector.put("type", "oms");
        connector.put("version", "1.0.0");
        connector.put("instances", List.of(instance));
        return Map.of("connectors", List.of(connector));
    }

    @Test
    void validateDoesNotWriteAndApplyPersistsReferencesOnly() {
        Map<String, Object> validated = service.validateConfig(validPayload());
        assertEquals(true, validated.get("valid"));
        assertEquals(true, validated.get("dryRun"));
        verify(connectorRepository, never()).save(any());
        verify(instanceRepository, never()).save(any());

        Map<String, Object> applied = service.applyConfig(validPayload());
        assertEquals(true, applied.get("valid"));
        assertEquals(true, applied.get("applied"));
        verify(connectorRepository).save(any(Connector.class));
        verify(instanceRepository).save(any(ConnectorInstance.class));
        verify(auditBridge).record(eq("maison-a"), isNull(), any(), eq("CONNECTOR_CONFIG_APPLY"),
            eq("CONNECTOR_CONFIG"), eq("declarative-config"), eq("SUCCESS"), any(), isNull(), any());
    }

    @Test
    void rejectsPlaintextCredentialPaymentOwnershipAndUnknownMapping() {
        Map<String, Object> payload = validPayload();
        @SuppressWarnings("unchecked")
        Map<String, Object> connector = ((List<Map<String, Object>>) payload.get("connectors")).get(0);
        @SuppressWarnings("unchecked")
        Map<String, Object> instance = ((List<Map<String, Object>>) connector.get("instances")).get(0);
        instance.put("credentialRef", "super-secret-literal");
        instance.put("mappingProfile", "UNKNOWN_V9");
        Map<String, Object> result = service.validateConfig(payload);
        assertEquals(false, result.get("valid"));
        @SuppressWarnings("unchecked")
        List<String> errors = (List<String>) result.get("errors");
        assertTrue(errors.stream().anyMatch(e -> e.contains("non-secret reference")));
        assertTrue(errors.stream().anyMatch(e -> e.contains("mappingProfile")));

        Map<String, Object> payment = new java.util.LinkedHashMap<>();
        Map<String, Object> pConnector = new java.util.LinkedHashMap<>();
        pConnector.put("id", "pay-live");
        pConnector.put("name", "Pay");
        pConnector.put("type", "payment");
        pConnector.put("version", "1.0.0");
        pConnector.put("instances", List.of(new java.util.LinkedHashMap<>(Map.of(
            "id", "pay-live-prod", "environment", "prod", "endpoint", "https://pay.example.test"))));
        payment.put("connectors", List.of(pConnector));
        Map<String, Object> invalid = service.validateConfig(payment);
        assertEquals(false, invalid.get("valid"));
    }

    @Test
    void applyIsFeatureFlaggedOffByDefault() {
        ReflectionTestUtils.setField(service, "configApplyEnabled", false);
        DcException error = assertThrows(DcException.class, () -> service.applyConfig(validPayload()));
        assertTrue(error.getMessage().contains("disabled"));
        verify(connectorRepository, never()).save(any());
    }

    @Test
    void getConnectorConfigReturnsEditableDefinitionAndRejectsPaymentOrMissing() {
        Connector connector = new Connector();
        connector.setId("oms-live");
        connector.setName("OMS Live");
        connector.setType("oms");
        connector.setVersion("1.0.0");
        connector.setStatus("unknown");
        connector.setOwner("INTEGRATION");
        connector.setSimulated(false);
        connector.setDescription("Live OMS");
        ConnectorInstance instance = new ConnectorInstance();
        instance.setId("oms-live-nonprod");
        instance.setConnectorId("oms-live");
        instance.setEnvironment("non-prod");
        instance.setEndpoint("https://oms.example.test");
        instance.setAuthMode("BEARER");
        instance.setCredentialRef("env:OMS_TOKEN");
        instance.setProvider("BAISON");
        instance.setMappingProfile("BAISON_V1");
        instance.setHealthPath("/health");
        instance.setTimeoutMs(1500);
        instance.setStatus("unknown");
        instance.setVersion("1.0.0");
        instance.setSimulated(false);
        instance.setConfigSource("DECLARATIVE_API");
        instance.setConfigVersion("v1");
        ConnectorInstance other = new ConnectorInstance();
        other.setId("other-instance");
        other.setConnectorId("other-connector");
        when(connectorRepository.findById("oms-live")).thenReturn(Optional.of(connector));
        when(instanceRepository.findAll()).thenReturn(List.of(other, instance));

        Map<String, Object> config = service.getConnectorConfig("oms-live");
        assertEquals("oms-live", config.get("id"));
        assertEquals("oms", config.get("type"));
        assertEquals(false, config.get("simulated"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> instances = (List<Map<String, Object>>) config.get("instances");
        assertEquals(1, instances.size());
        assertEquals("https://oms.example.test", instances.get(0).get("endpoint"));
        assertEquals("env:OMS_TOKEN", instances.get(0).get("credentialRef"));
        assertEquals("BAISON", instances.get(0).get("provider"));
        assertEquals(1500, instances.get(0).get("timeoutMs"));

        Connector payment = new Connector();
        payment.setId("pay");
        payment.setType("payment");
        when(connectorRepository.findById("pay")).thenReturn(Optional.of(payment));
        DcException forbidden = assertThrows(DcException.class, () -> service.getConnectorConfig("pay"));
        assertTrue(forbidden.getMessage().contains("Payment Runtime"));

        when(connectorRepository.findById("missing")).thenReturn(Optional.empty());
        assertThrows(DcException.class, () -> service.getConnectorConfig("missing"));
    }
}
