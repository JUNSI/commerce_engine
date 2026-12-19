package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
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

    IntegrationGovernanceService service;
    Connector connector;
    ConnectorInstance instance;
    MaisonConnectorBinding binding;

    @BeforeEach
    void setUp() {
        service = new IntegrationGovernanceService(connectorRepository, instanceRepository, bindingRepository);
        ReflectionTestUtils.setField(service, "simulatorAllowed", true);
        ReflectionTestUtils.setField(service, "authorizationRepository", authorizationRepository);
        ReflectionTestUtils.setField(service, "switchHistoryRepository", switchHistoryRepository);
        ReflectionTestUtils.setField(service, "messageAuditRepository", messageAuditRepository);
        ReflectionTestUtils.setField(service, "siemAuditForwarder", siemAuditForwarder);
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
        when(instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc("oms-baison"))
            .thenReturn(Optional.of(instance));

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
        assertEquals("SEED", view.get("healthSource"));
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
        when(instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc("oms-baozun"))
            .thenReturn(Optional.of(unboundInstance));

        Map<String, Object> view = service.landscape().get(0);
        assertEquals(false, view.get("authorized"));
        assertEquals("NONE", view.get("authorizationSource"));
        assertEquals(false, view.get("bound"));
        assertEquals(true, view.get("simulated"));
        assertEquals("OMS_SIMULATOR:oms-baozun", view.get("source"));
        assertEquals(false, view.get("switchable"));
        assertEquals("unknown", view.get("status"));
        assertEquals(false, view.get("probed"));
        assertEquals("SEED", view.get("healthSource"));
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
        when(instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc("oms-baozun"))
            .thenReturn(Optional.of(omsInstance("oms-baozun-nonprod")));
        when(instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc("payment-alipay"))
            .thenReturn(Optional.empty());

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
        when(instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc("oms-baison"))
            .thenReturn(Optional.of(instance));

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

        Map<String, Object> result = service.queryAvailability(
            Map.of("sku", "RING-001", "simulateResult", "timeout"));

        assertEquals("TIMEOUT", result.get("status"));
        assertEquals(false, result.get("available"));
        assertEquals(true, result.get("simulated"));
        assertEquals("OMS_SIMULATOR:oms-baison", result.get("source"));
        assertEquals("BAISON_V1", result.get("mappedFrom"));
        assertEquals(true, result.get("retryable"));
        assertEquals(false, result.get("explicitReject"));
        assertEquals(false, result.get("cacheable"));
        assertEquals(false, result.get("inventoryPromise"));
        assertEquals(false, result.get("allocationImplemented"));
        assertEquals("DEFAULT", result.get("nodeCode"));
        assertEquals("web", result.get("channel"));
        assertEquals("DEFAULT", result.get("sellingEntityId"));
        assertEquals("cn", result.get("marketId"));
        assertEquals("maison-a", result.get("tenantId"));
        assertEquals("maison-a", result.get("maisonId"));
        assertEquals("OMS-Baison", result.get("connectorName"));
        ArgumentCaptor<Connector> saved = ArgumentCaptor.forClass(Connector.class);
        verify(connectorRepository).save(saved.capture());
        assertEquals(false, saved.getValue().getLastOperationSuccess());
        assertEquals("availability", saved.getValue().getLastOperationAction());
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
        when(instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc("oms-baozun"))
            .thenReturn(Optional.of(omsInstance("oms-baozun-nonprod")));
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
        when(instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc("oms-baozun"))
            .thenReturn(Optional.of(omsInstance("oms-baozun-nonprod")));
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
        when(instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc("oms-baozun"))
            .thenReturn(Optional.of(targetInstance));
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

        Map<String, Object> result = service.switchOms("oms-baozun", "planned failover", "alice");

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
        verify(connectorRepository).save(target);
        assertEquals("switch", target.getLastOperationAction());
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
        when(instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc("oms-baison"))
            .thenReturn(Optional.of(instance));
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
