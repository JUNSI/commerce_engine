package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.apps.integration.connector.spoke.SpokeGate;
import com.deepcommerce.apps.integration.connector.spoke.SpokeReadinessService;
import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IntegrationGovernanceServiceTest {

    @Mock ConnectorRepository connectorRepository;
    @Mock ConnectorInstanceRepository instanceRepository;
    @Mock MaisonConnectorBindingRepository bindingRepository;
    @Mock OmsConnectorAuthorizationRepository authorizationRepository;
    @Mock OmsSwitchHistoryRepository switchHistoryRepository;
    @Mock MessageAuditRepository messageAuditRepository;
    @Mock SiemAuditForwarder siemAuditForwarder;
    @Mock OmsSellableProjectionService sellableProjectionService;
    @Mock ConnectorOperationEventRepository operationEventRepository;
    @Mock ConnectorHealthCheckRepository healthCheckRepository;

    IntegrationGovernanceService service;
    Connector connector;
    ConnectorInstance instance;
    MaisonConnectorBinding binding;

    @BeforeEach
    void setUp() {
        // Default spoke settings are non-live, so the fail-closed live gate passes through.
        service = new IntegrationGovernanceService(connectorRepository, instanceRepository, bindingRepository,
            new SpokeGate(new SpokeReadinessService()), org.mockito.Mockito.mock(org.springframework.core.env.Environment.class));
        ReflectionTestUtils.setField(service, "simulatorAllowed", true);
        ReflectionTestUtils.setField(service, "authorizationRepository", authorizationRepository);
        ReflectionTestUtils.setField(service, "switchHistoryRepository", switchHistoryRepository);
        ReflectionTestUtils.setField(service, "messageAuditRepository", messageAuditRepository);
        ReflectionTestUtils.setField(service, "siemAuditForwarder", siemAuditForwarder);
        ReflectionTestUtils.setField(service, "sellableProjectionService", sellableProjectionService);
        ReflectionTestUtils.setField(service, "operationEventRepository", operationEventRepository);
        ReflectionTestUtils.setField(service, "healthCheckRepository", healthCheckRepository);
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());

        lenient().when(bindingRepository.findByConnectorTypeAndConnectorId("oms", "oms-baison"))
            .thenReturn(List.of());
        lenient().when(bindingRepository.findByConnectorTypeAndConnectorId("oms", "oms-baozun"))
            .thenReturn(List.of());
        lenient().when(authorizationRepository.findByTenantIdAndMaisonId("maison-a", "maison-a"))
            .thenReturn(List.of());
        lenient().when(authorizationRepository.findByTenantIdAndMaisonIdAndConnectorId(any(), any(), any()))
            .thenReturn(Optional.empty());

        connector = new Connector();
        connector.setId("oms-baison");
        connector.setName("OMS-Baison");
        connector.setType("oms");
        connector.setVersion("2.1.0");
        connector.setStatus("healthy");
        connector.setSimulated(true);
        connector.setOwner("INTEGRATION");

        instance = new ConnectorInstance();
        instance.setId("oms-baison-nonprod");
        instance.setConnectorId("oms-baison");
        instance.setEnvironment("non-prod");
        instance.setEndpoint("sim://oms-baison");
        instance.setStatus("healthy");
        instance.setVersion("2.1.0");
        instance.setSimulated(true);

        binding = new MaisonConnectorBinding();
        binding.setTenantId("maison-a");
        binding.setMaisonId("maison-a");
        binding.setConnectorType("oms");
        binding.setConnectorId("oms-baison");
        binding.setInstanceId("oms-baison-nonprod");
        binding.setAuthorized(true);
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private Connector omsConnector(String id, String name) {
        Connector c = new Connector();
        c.setId(id);
        c.setName(name);
        c.setType("oms");
        c.setVersion("1.8.3");
        c.setStatus("healthy");
        c.setSimulated(true);
        c.setOwner("INTEGRATION");
        return c;
    }

    private ConnectorInstance omsInstance(String id) {
        ConnectorInstance i = new ConnectorInstance();
        i.setId(id);
        i.setConnectorId(id.replace("-nonprod", ""));
        i.setEnvironment("non-prod");
        i.setEndpoint("sim://" + id);
        i.setStatus("healthy");
        i.setVersion("1.8.3");
        i.setSimulated(true);
        return i;
    }

    @Test
    void landscapeExposesAuthorizedBindingHonestHealthAndSimulatedSource() {
        when(bindingRepository.findByTenantIdAndMaisonId("maison-a", "maison-a")).thenReturn(List.of(binding));
        when(connectorRepository.findAllByOrderByTypeAscNameAsc()).thenReturn(List.of(connector));
        when(instanceRepository.findAll()).thenReturn(List.of(instance));

        List<Map<String, Object>> rows = service.landscape();
        assertEquals(1, rows.size());
        Map<String, Object> view = rows.get(0);
        assertEquals("oms-baison", view.get("connectorId"));
        assertEquals(true, view.get("authorized"));
        assertEquals("BINDING", view.get("authorizationSource"));
        assertEquals(true, view.get("bound"));
        assertEquals(true, view.get("simulated"));
        assertEquals("OMS_SIMULATOR:oms-baison", view.get("source"));
        assertEquals("non-prod", view.get("environment"));
        assertEquals("unknown", view.get("status"));
        assertEquals("healthy", view.get("storedStatus"));
        assertEquals(false, view.get("probed"));
        assertEquals("SIMULATED_UNPROBED", view.get("healthSource"));
        assertNull(view.get("lastCheckedAt"));
        assertNotNull(view.get("healthDetail"));
        assertEquals(false, view.get("readOnly"));
        assertEquals(false, view.get("switchable"));
    }

    @Test
    void landscapeMarksUnboundOmsUnauthorizedAndSimEndpointSimulatedEvenWhenFlagFalse() {
        Connector unbound = omsConnector("oms-baozun", "OMS-Baozun");
        unbound.setSimulated(false);
        ConnectorInstance unboundInstance = omsInstance("oms-baozun-nonprod");
        unboundInstance.setConnectorId("oms-baozun");
        unboundInstance.setSimulated(false);
        when(bindingRepository.findByTenantIdAndMaisonId("maison-a", "maison-a")).thenReturn(List.of(binding));
        when(connectorRepository.findAllByOrderByTypeAscNameAsc()).thenReturn(List.of(unbound));
        when(instanceRepository.findAll()).thenReturn(List.of(unboundInstance));

        Map<String, Object> view = service.landscape().get(0);
        assertEquals(false, view.get("authorized"));
        assertEquals("NONE", view.get("authorizationSource"));
        assertEquals(false, view.get("bound"));
        assertEquals(true, view.get("simulated"));
        assertEquals("OMS_SIMULATOR:oms-baozun", view.get("source"));
        assertEquals(false, view.get("switchable"));
        assertEquals("unknown", view.get("status"));
        assertEquals(false, view.get("probed"));
        assertEquals("SIMULATED_UNPROBED", view.get("healthSource"));
    }

    @Test
    void landscapeMarksExplicitlyAuthorizedTargetSwitchableAndPaymentReadOnly() {
        Connector target = omsConnector("oms-baozun", "OMS-Baozun");
        Connector payment = new Connector();
        payment.setId("payment-alipay");
        payment.setName("Alipay");
        payment.setType("payment");
        payment.setVersion("3.0.1");
        payment.setStatus("healthy");
        payment.setSimulated(true);
        payment.setOwner("PAYMENT");
        when(bindingRepository.findByTenantIdAndMaisonId("maison-a", "maison-a")).thenReturn(List.of(binding));
        when(authorizationRepository.findByTenantIdAndMaisonId("maison-a", "maison-a"))
            .thenReturn(List.of(authorization("maison-a", "maison-a", "oms-baozun", true, "ADMIN")));
        when(connectorRepository.findAllByOrderByTypeAscNameAsc()).thenReturn(List.of(target, payment));
        when(instanceRepository.findAll()).thenReturn(List.of(omsInstance("oms-baozun-nonprod")));

        List<Map<String, Object>> rows = service.landscape();
        Map<String, Object> targetView = rows.stream()
            .filter(row -> "oms-baozun".equals(row.get("connectorId"))).findFirst().orElseThrow();
        assertEquals(true, targetView.get("authorized"));
        assertEquals("ADMIN", targetView.get("authorizationSource"));
        assertEquals(true, targetView.get("switchable"));
        Map<String, Object> paymentView = rows.stream()
            .filter(row -> "payment-alipay".equals(row.get("connectorId"))).findFirst().orElseThrow();
        assertEquals(true, paymentView.get("readOnly"));
        assertTrue(String.valueOf(paymentView.get("readOnlyReason")).contains("Payment Runtime"));
        assertEquals(false, paymentView.get("switchable"));
    }

    @Test
    void landscapeMarksGroupWorkspaceReadOnlyWithNoAuthorizedOms() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("group").build());
        when(connectorRepository.findAllByOrderByTypeAscNameAsc()).thenReturn(List.of(connector));
        when(instanceRepository.findAll()).thenReturn(List.of(instance));

        Map<String, Object> view = service.landscape().get(0);
        assertEquals(false, view.get("authorized"));
        assertEquals("GROUP_READ_ONLY", view.get("authorizationSource"));
        assertEquals(true, view.get("readOnly"));
        assertEquals(false, view.get("switchable"));
        verify(bindingRepository, never()).findByTenantIdAndMaisonId(any(), any());
    }

    @Test
    void availabilityReturnsTypedTimeoutWithoutFakeSuccess() {
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms"))
            .thenReturn(Optional.of(binding));
        when(connectorRepository.findById("oms-baison")).thenReturn(Optional.of(connector));
        when(instanceRepository.findById("oms-baison-nonprod")).thenReturn(Optional.of(instance));
        Map<String, Object> availability = new java.util.LinkedHashMap<>();
        availability.put("status", "TIMEOUT");
        availability.put("available", false);
        availability.put("simulated", true);
        availability.put("source", "OMS_SIMULATOR:oms-baison");
        availability.put("mappedFrom", "BAISON_V1");
        availability.put("retryable", true);
        availability.put("explicitReject", false);
        availability.put("cacheable", false);
        availability.put("inventoryPromise", false);
        availability.put("allocationImplemented", false);
        availability.put("nodeCode", "DEFAULT");
        availability.put("channel", "web");
        availability.put("sellingEntityId", "DEFAULT");
        availability.put("marketId", "cn");
        availability.put("tenantId", "maison-a");
        availability.put("maisonId", "maison-a");
        availability.put("connectorName", "OMS-Baison");
        availability.put("message", "OMS dependency timed out; outcome unknown");
        when(sellableProjectionService.query(any(), any(), any(), any())).thenReturn(availability);

        Map<String, Object> result = service.queryAvailability(
            Map.of("sku", "RING-001", "simulateResult", "timeout"));

        assertEquals("TIMEOUT", result.get("status"));
        assertEquals(false, result.get("available"));
        assertEquals("maison-a", result.get("tenantId"));
        verify(connectorRepository, never()).save(any());
        ArgumentCaptor<ConnectorOperationEvent> event = ArgumentCaptor.forClass(ConnectorOperationEvent.class);
        verify(operationEventRepository).save(event.capture());
        assertEquals("availability", event.getValue().getAction());
        assertEquals("FAILED", event.getValue().getStatus());
        assertEquals("TIMEOUT", event.getValue().getAvailabilityStatus());
        assertEquals(false, event.getValue().getSuccess());
        assertEquals("maison-a", event.getValue().getMaisonId());
    }

    @Test
    void queryAvailabilityAndCachedSellableBlockGroupWorkspace() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("group").build());
        DcException queryError = assertThrows(DcException.class,
            () -> service.queryAvailability(Map.of("sku", "RING-001")));
        assertTrue(queryError.getMessage().contains("Group workspace"));
        DcException cachedError = assertThrows(DcException.class,
            () -> service.cachedSellable("RING-001", "web", "N1", null));
        assertTrue(cachedError.getMessage().contains("Group workspace"));
    }

    @Test
    void simulatorIsRejectedWhenDisabledByConfiguration() {
        ReflectionTestUtils.setField(service, "simulatorAllowed", false);
        DcException error = assertThrows(DcException.class,
            () -> service.queryAvailability(Map.of("sku", "RING-001", "simulateResult", "timeout")));
        assertEquals("Simulator is disabled in this environment", error.getMessage());
    }

    @Test
    void switchOmsRejectsGroupWorkspaceAndNonMaisonScope() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("group").build());
        DcException groupError = assertThrows(DcException.class,
            () -> service.switchOms("oms-baozun", "failover", "alice"));
        assertTrue(groupError.getMessage().contains("Group workspace is read-only"));

        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").build());
        DcException noMaison = assertThrows(DcException.class,
            () -> service.switchOms("oms-baozun", "failover", "alice"));
        assertTrue(noMaison.getMessage().contains("Maison workspace scope"));
        verifyNoInteractions(connectorRepository, bindingRepository, switchHistoryRepository);
    }

    @Test
    void switchOmsRequiresReasonBeforeMutatingAnything() {
        DcException missing = assertThrows(DcException.class,
            () -> service.switchOms("oms-baozun", "  ", "alice"));
        assertTrue(missing.getMessage().contains("reason is required"));
        verifyNoInteractions(connectorRepository, bindingRepository, switchHistoryRepository);
    }

    @Test
    void switchOmsRejectsUnauthorizedTargetWithoutSideEffects() {
        Connector target = omsConnector("oms-baozun", "OMS-Baozun");
        when(connectorRepository.findById("oms-baozun")).thenReturn(Optional.of(target));
        when(instanceRepository.findAll()).thenReturn(List.of(omsInstance("oms-baozun-nonprod")));
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms"))
            .thenReturn(Optional.of(binding));

        DcException error = assertThrows(DcException.class,
            () -> service.switchOms("oms-baozun", "planned failover", "alice"));
        assertTrue(error.getMessage().contains("not authorized for this Maison"));
        verify(bindingRepository, never()).save(any());
        verify(connectorRepository, never()).save(any());
        verify(switchHistoryRepository, never()).save(any());
        verify(messageAuditRepository, never()).save(any());
        assertEquals("oms-baison", binding.getConnectorId());
    }

    @Test
    void switchOmsRejectsCrossMaisonBindingConflict() {
        Connector target = omsConnector("oms-baozun", "OMS-Baozun");
        MaisonConnectorBinding otherMaison = new MaisonConnectorBinding();
        otherMaison.setTenantId("maison-b");
        otherMaison.setMaisonId("maison-b");
        otherMaison.setConnectorType("oms");
        otherMaison.setConnectorId("oms-baozun");
        otherMaison.setAuthorized(true);
        when(connectorRepository.findById("oms-baozun")).thenReturn(Optional.of(target));
        when(instanceRepository.findAll()).thenReturn(List.of(omsInstance("oms-baozun-nonprod")));
        when(bindingRepository.findByConnectorTypeAndConnectorId("oms", "oms-baozun"))
            .thenReturn(List.of(otherMaison));

        DcException error = assertThrows(DcException.class,
            () -> service.switchOms("oms-baozun", "planned failover", "alice"));
        assertTrue(error.getMessage().contains("already bound to another Maison"));
        verify(bindingRepository, never()).save(any());
        verify(switchHistoryRepository, never()).save(any());
    }

    @Test
    void switchOmsRejectsPaymentConnectorReadOnly() {
        Connector payment = new Connector();
        payment.setId("payment-alipay");
        payment.setName("Alipay");
        payment.setType("payment");
        payment.setStatus("healthy");
        payment.setOwner("PAYMENT");
        when(connectorRepository.findById("payment-alipay")).thenReturn(Optional.of(payment));

        DcException error = assertThrows(DcException.class,
            () -> service.switchOms("payment-alipay", "should fail", "alice"));
        assertTrue(error.getMessage().contains("Payment Runtime"));
        verify(bindingRepository, never()).save(any());
    }

    @Test
    void switchOmsUpdatesBindingWritesHistoryAndAudit() {
        Connector target = omsConnector("oms-baozun", "OMS-Baozun");
        ConnectorInstance targetInstance = omsInstance("oms-baozun-nonprod");
        when(connectorRepository.findById("oms-baozun")).thenReturn(Optional.of(target));
        when(instanceRepository.findById("oms-baozun-nonprod")).thenReturn(Optional.of(targetInstance));
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms"))
            .thenReturn(Optional.of(binding));
        when(bindingRepository.findByConnectorTypeAndConnectorId("oms", "oms-baozun"))
            .thenReturn(List.of(binding));
        when(authorizationRepository.findByTenantIdAndMaisonIdAndConnectorId("maison-a", "maison-a", "oms-baozun"))
            .thenReturn(Optional.of(authorization("maison-a", "maison-a", "oms-baozun", true, "ADMIN")));
        when(switchHistoryRepository.save(any(OmsSwitchHistory.class))).thenAnswer(inv -> {
            OmsSwitchHistory history = inv.getArgument(0);
            history.setId(99L);
            return history;
        });
        when(messageAuditRepository.save(any(MessageAudit.class))).thenAnswer(inv -> {
            MessageAudit audit = inv.getArgument(0);
            audit.setId(77L);
            return audit;
        });

        Map<String, Object> result = service.switchOms(
            "oms-baozun", "planned failover", "alice", "oms-baozun-nonprod", "non-prod", true);

        assertEquals("oms-baozun", result.get("connectorId"));
        assertEquals("oms-baison", result.get("fromConnectorId"));
        assertEquals("ADMIN", result.get("authorizationSource"));
        assertEquals("planned failover", result.get("reason"));
        assertEquals("alice", result.get("operatedBy"));
        assertEquals(false, result.get("idempotent"));
        assertEquals(99L, result.get("historyId"));
        assertEquals(77L, result.get("auditLogId"));
        assertEquals("oms-baozun", binding.getConnectorId());
        assertEquals(true, binding.getAuthorized());
        verify(bindingRepository).save(binding);
        assertEquals("oms-baozun-nonprod", binding.getInstanceId());
        verify(connectorRepository, never()).save(any());
        ArgumentCaptor<ConnectorOperationEvent> op = ArgumentCaptor.forClass(ConnectorOperationEvent.class);
        verify(operationEventRepository).save(op.capture());
        assertEquals("switch", op.getValue().getAction());
        assertEquals("COMPLETED", op.getValue().getStatus());
        assertEquals("oms-baison", op.getValue().getRelatedConnectorId());
        ArgumentCaptor<OmsSwitchHistory> history = ArgumentCaptor.forClass(OmsSwitchHistory.class);
        verify(switchHistoryRepository).save(history.capture());
        assertEquals("oms-baison", history.getValue().getFromConnectorId());
        assertEquals("oms-baozun", history.getValue().getToConnectorId());
        assertEquals("planned failover", history.getValue().getReason());
        assertEquals("alice", history.getValue().getOperatedBy());
        assertEquals("maison-a", history.getValue().getMaisonId());
        ArgumentCaptor<MessageAudit> audit = ArgumentCaptor.forClass(MessageAudit.class);
        verify(messageAuditRepository).save(audit.capture());
        assertEquals("oms_switch", audit.getValue().getOperation());
        assertTrue(audit.getValue().getPayload().contains("planned failover"));
        verify(siemAuditForwarder).emit(eq("maison-a"), eq("alice"), eq("OMS_SWITCH"),
            eq("ConnectorBinding"), eq("oms-baozun"), eq("SUCCESS"), any(), any());
    }

    @Test
    void switchOmsIsIdempotentForSameTargetWithoutDuplicateHistory() {
        when(connectorRepository.findById("oms-baison")).thenReturn(Optional.of(connector));
        when(instanceRepository.findAll()).thenReturn(List.of(instance));
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms"))
            .thenReturn(Optional.of(binding));
        when(bindingRepository.findByConnectorTypeAndConnectorId("oms", "oms-baison"))
            .thenReturn(List.of(binding));

        Map<String, Object> result = service.switchOms("oms-baison", "repeat request", "bob");

        assertEquals(true, result.get("idempotent"));
        assertNull(result.get("historyId"));
        assertEquals("BINDING", result.get("authorizationSource"));
        assertEquals("oms-baison", binding.getConnectorId());
        verify(bindingRepository, never()).save(any());
        verify(connectorRepository, never()).save(any());
        verify(switchHistoryRepository, never()).save(any());
    }


    @Test
    void switchOmsRequiresExplicitAcknowledgementWhenTargetHealthIsUnprobed() {
        Connector target = omsConnector("oms-baozun", "OMS-Baozun");
        when(connectorRepository.findById("oms-baozun")).thenReturn(Optional.of(target));
        when(instanceRepository.findById("oms-baozun-nonprod"))
            .thenReturn(Optional.of(omsInstance("oms-baozun-nonprod")));
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms"))
            .thenReturn(Optional.of(binding));
        when(bindingRepository.findByConnectorTypeAndConnectorId("oms", "oms-baozun"))
            .thenReturn(List.of(binding));
        when(authorizationRepository.findByTenantIdAndMaisonIdAndConnectorId("maison-a", "maison-a", "oms-baozun"))
            .thenReturn(Optional.of(authorization("maison-a", "maison-a", "oms-baozun", true, "ADMIN")));

        DcException error = assertThrows(DcException.class,
            () -> service.switchOms("oms-baozun", "planned failover", "alice",
                "oms-baozun-nonprod", "non-prod", false));
        assertTrue(error.getMessage().contains("acknowledgeUnprobed"));
        verify(bindingRepository, never()).save(any());
        verify(switchHistoryRepository, never()).save(any());
    }

    @Test
    void landscapeSelectsInstanceFromRequestedEnvironmentInsteadOfFirstAlphabetically() {
        ConnectorInstance prod = omsInstance("oms-baozun-prod");
        prod.setConnectorId("oms-baozun");
        prod.setEnvironment("prod");
        prod.setEndpoint("sim://oms-baozun-prod");
        ConnectorInstance sit = omsInstance("oms-baozun-sit");
        sit.setConnectorId("oms-baozun");
        sit.setEnvironment("sit");
        sit.setEndpoint("sim://oms-baozun-sit");
        when(bindingRepository.findByTenantIdAndMaisonId("maison-a", "maison-a")).thenReturn(List.of(binding));
        when(connectorRepository.findAllByOrderByTypeAscNameAsc()).thenReturn(List.of(omsConnector("oms-baozun", "OMS-Baozun")));
        when(instanceRepository.findAll()).thenReturn(List.of(prod, sit));

        Map<String, Object> view = service.landscape("prod", Map.of()).get(0);
        assertEquals("oms-baozun-prod", view.get("instanceId"));
        assertEquals("prod", view.get("environment"));
        assertTrue(service.landscape("sit", Map.of()).stream()
            .anyMatch(row -> "oms-baozun-sit".equals(row.get("instanceId"))));
    }

    @Test
    void landscapeFiltersServerSideAndUsesScopedOperationEventsOnly() {
        when(bindingRepository.findByTenantIdAndMaisonId("maison-a", "maison-a")).thenReturn(List.of(binding));
        when(connectorRepository.findAllByOrderByTypeAscNameAsc()).thenReturn(List.of(connector));
        when(instanceRepository.findAll()).thenReturn(List.of(instance));
        ConnectorOperationEvent event = new ConnectorOperationEvent();
        event.setTenantId("maison-a");
        event.setMaisonId("maison-a");
        event.setConnectorId("oms-baison");
        event.setAction("availability");
        event.setStatus("COMPLETED");
        event.setAvailabilityStatus("OUT_OF_STOCK");
        event.setSuccess(true);
        event.setActor("alice");
        when(operationEventRepository.findTop100ByTenantIdAndMaisonIdOrderByOperatedAtDescIdDesc("maison-a", "maison-a"))
            .thenReturn(List.of(event));

        List<Map<String, Object>> rows = service.landscape(null, Map.of("type", "oms", "status", "unprobed"));
        assertEquals(1, rows.size());
        @SuppressWarnings("unchecked")
        Map<String, Object> last = (Map<String, Object>) rows.get(0).get("lastOperation");
        assertEquals("availability", last.get("action"));
        assertEquals("OUT_OF_STOCK", last.get("availabilityStatus"));
        assertEquals(true, last.get("success"));

        assertTrue(service.landscape(null, Map.of("type", "payment")).isEmpty());
        verify(operationEventRepository, never())
            .findTop100ByTenantIdAndMaisonIdOrderByOperatedAtDescIdDesc("maison-b", "maison-b");
    }

    @Test
    void availabilityFailsClosedWhenProjectionServiceIsUnavailableAndValidatesSimulation() {
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms"))
            .thenReturn(Optional.of(binding));
        when(connectorRepository.findById("oms-baison")).thenReturn(Optional.of(connector));
        when(instanceRepository.findById("oms-baison-nonprod")).thenReturn(Optional.of(instance));

        DcException invalidSim = assertThrows(DcException.class,
            () -> service.queryAvailability(Map.of("sku", "RING-001", "simulateResult", "not-a-mode")));
        assertTrue(invalidSim.getMessage().contains("Unsupported simulateResult"));

        ReflectionTestUtils.setField(service, "sellableProjectionService", null);
        DcException unavailable = assertThrows(DcException.class,
            () -> service.queryAvailability(Map.of("sku", "RING-001")));
        assertEquals(com.deepcommerce.platform.error.DcErrorCode.DEPENDENCY_UNAVAILABLE, unavailable.getErrorCode());
    }

    @Test
    void outOfStockIsCompletedBusinessAnswerNotOperationFailure() {
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms"))
            .thenReturn(Optional.of(binding));
        when(connectorRepository.findById("oms-baison")).thenReturn(Optional.of(connector));
        when(instanceRepository.findById("oms-baison-nonprod")).thenReturn(Optional.of(instance));
        when(sellableProjectionService.query(any(), any(), any(), any()))
            .thenReturn(new java.util.LinkedHashMap<>(Map.of(
                "status", "OUT_OF_STOCK", "available", false, "message", "Confirmed out of stock")));

        Map<String, Object> result = service.queryAvailability(Map.of("sku", "RING-001"));
        assertEquals("OUT_OF_STOCK", result.get("status"));
        ArgumentCaptor<ConnectorOperationEvent> event = ArgumentCaptor.forClass(ConnectorOperationEvent.class);
        verify(operationEventRepository).save(event.capture());
        assertEquals("COMPLETED", event.getValue().getStatus());
        assertEquals("OUT_OF_STOCK", event.getValue().getAvailabilityStatus());
        assertEquals(true, event.getValue().getSuccess());
    }

    private OmsConnectorAuthorization authorization(String tenantId, String maisonId, String connectorId,
                                                    boolean authorized, String source) {
        OmsConnectorAuthorization authorization = new OmsConnectorAuthorization();
        authorization.setTenantId(tenantId);
        authorization.setMaisonId(maisonId);
        authorization.setConnectorId(connectorId);
        authorization.setAuthorized(authorized);
        authorization.setAuthorizationSource(source);
        return authorization;
    }
}
