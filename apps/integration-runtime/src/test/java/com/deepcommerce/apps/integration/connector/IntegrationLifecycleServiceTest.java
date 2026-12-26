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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IntegrationLifecycleServiceTest {

    @Mock ConnectorRepository connectorRepository;
    @Mock ConnectorInstanceRepository instanceRepository;
    @Mock MaisonConnectorBindingRepository bindingRepository;
    @Mock ConnectorHealthCheckRepository healthCheckRepository;
    @Mock ConnectorOperationEventRepository operationEventRepository;
    @Mock IntegrationAuditBridge auditBridge;

    IntegrationLifecycleService service;

    @BeforeEach
    void setUp() {
        service = new IntegrationLifecycleService(connectorRepository, instanceRepository, bindingRepository,
            healthCheckRepository, operationEventRepository);
        ReflectionTestUtils.setField(service, "auditBridge", auditBridge);
        ReflectionTestUtils.setField(service, "lifecycleEnabled", true);
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        lenient().when(instanceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(connectorRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(operationEventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private Connector connector(boolean retired, boolean simulated) {
        Connector connector = new Connector();
        connector.setId("oms-live");
        connector.setName("OMS Live");
        connector.setType("oms");
        connector.setRetired(retired);
        connector.setSimulated(simulated);
        return connector;
    }

    private ConnectorInstance instance(boolean enabled) {
        ConnectorInstance instance = new ConnectorInstance();
        instance.setId("oms-live-nonprod");
        instance.setConnectorId("oms-live");
        instance.setEnvironment("non-prod");
        instance.setEndpoint("https://oms.example.test");
        instance.setEnabled(enabled);
        instance.setSimulated(false);
        return instance;
    }

    private void stub(Connector connector, ConnectorInstance instance) {
        lenient().when(connectorRepository.findById("oms-live")).thenReturn(Optional.of(connector));
        lenient().when(instanceRepository.findAll()).thenReturn(List.of(instance));
    }

    @Test
    void disableEnableIdempotentAndAudited() {
        Connector connector = connector(false, false);
        ConnectorInstance instance = instance(true);
        stub(connector, instance);
        ConnectorHealthCheck healthy = new ConnectorHealthCheck();
        healthy.setStatus("healthy");
        when(healthCheckRepository.findTopByConnectorIdAndInstanceIdOrderByCheckedAtDescIdDesc("oms-live", "oms-live-nonprod"))
            .thenReturn(Optional.of(healthy));
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms"))
            .thenReturn(Optional.empty());

        Map<String, Object> disabled = service.setLifecycle("oms-live", null, null, "disable", "maintenance", false);
        assertEquals(false, disabled.get("enabled"));
        assertEquals(false, disabled.get("idempotent"));
        verify(operationEventRepository, times(1)).save(any());

        Map<String, Object> again = service.setLifecycle("oms-live", null, null, "disable", "maintenance", false);
        assertEquals(true, again.get("idempotent"));
        verify(operationEventRepository, times(1)).save(any());

        Map<String, Object> enabled = service.setLifecycle("oms-live", null, null, "enable", "back online", false);
        assertEquals(true, enabled.get("enabled"));
        verify(operationEventRepository, times(2)).save(any());
    }

    @Test
    void enableUnhealthyRequiresAcknowledgement() {
        Connector connector = connector(false, false);
        ConnectorInstance instance = instance(false);
        stub(connector, instance);
        ConnectorHealthCheck unhealthy = new ConnectorHealthCheck();
        unhealthy.setStatus("unhealthy");
        when(healthCheckRepository.findTopByConnectorIdAndInstanceIdOrderByCheckedAtDescIdDesc("oms-live", "oms-live-nonprod"))
            .thenReturn(Optional.of(unhealthy));

        DcException error = assertThrows(DcException.class,
            () -> service.setLifecycle("oms-live", null, null, "enable", "force", false));
        assertTrue(error.getMessage().contains("HEALTH_ACK_REQUIRED"));

        Map<String, Object> enabled = service.setLifecycle("oms-live", null, null, "enable", "force", true);
        assertEquals(true, enabled.get("enabled"));
    }

    @Test
    void disableActiveBindingRejected() {
        Connector connector = connector(false, false);
        ConnectorInstance instance = instance(true);
        stub(connector, instance);
        MaisonConnectorBinding binding = new MaisonConnectorBinding();
        binding.setConnectorId("oms-live");
        binding.setInstanceId("oms-live-nonprod");
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms"))
            .thenReturn(Optional.of(binding));

        DcException error = assertThrows(DcException.class,
            () -> service.setLifecycle("oms-live", null, null, "disable", "oops", false));
        assertTrue(error.getMessage().contains("BOUND_CANNOT_DISABLE"));
    }

    @Test
    void retiredIsReadOnlyAndRestoreWorks() {
        Connector connector = connector(true, false);
        ConnectorInstance instance = instance(true);
        stub(connector, instance);

        DcException error = assertThrows(DcException.class,
            () -> service.setLifecycle("oms-live", null, null, "enable", "x", false));
        assertTrue(error.getMessage().contains("RETIRED_READ_ONLY"));

        Map<String, Object> restored = service.setRetired("oms-live", false, "bring back");
        assertEquals(false, restored.get("retired"));
        Map<String, Object> idempotent = service.setRetired("oms-live", false, "bring back");
        assertEquals(true, idempotent.get("idempotent"));
    }

    @Test
    void flagOffAndMissingReasonAndPaymentRejected() {
        ReflectionTestUtils.setField(service, "lifecycleEnabled", false);
        assertThrows(DcException.class, () -> service.setLifecycle("oms-live", null, null, "disable", "x", false));
        ReflectionTestUtils.setField(service, "lifecycleEnabled", true);

        Connector connector = connector(false, false);
        ConnectorInstance instance = instance(true);
        stub(connector, instance);
        assertThrows(DcException.class, () -> service.setLifecycle("oms-live", null, null, "disable", "  ", false));

        Connector payment = connector(false, false);
        payment.setId("pay-1");
        payment.setType("payment");
        when(connectorRepository.findById("pay-1")).thenReturn(Optional.of(payment));
        assertThrows(DcException.class, () -> service.setLifecycle("pay-1", null, null, "disable", "x", false));
    }

    @Test
    void bulkReportsPerConnectorOutcome() {
        Connector ok = connector(false, true);
        ConnectorInstance okInstance = instance(true);
        Connector bad = connector(false, false);
        bad.setId("oms-bad");
        ConnectorInstance badInstance = instance(true);
        badInstance.setConnectorId("oms-bad");
        badInstance.setId("oms-bad-nonprod");
        when(connectorRepository.findById("oms-live")).thenReturn(Optional.of(ok));
        when(connectorRepository.findById("oms-bad")).thenReturn(Optional.of(bad));
        when(instanceRepository.findAll()).thenReturn(List.of(okInstance, badInstance));
        MaisonConnectorBinding bound = new MaisonConnectorBinding();
        bound.setConnectorId("oms-bad");
        bound.setInstanceId("oms-bad-nonprod");
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType(anyString(), anyString(), anyString()))
            .thenReturn(Optional.of(bound));

        Map<String, Object> result = service.bulk(List.of("oms-live", "oms-bad"), "disable", "batch maintenance", false);
        assertEquals(2, result.get("total"));
        assertEquals(1, result.get("succeeded"));
        assertEquals(1, result.get("failed"));
    }
}
