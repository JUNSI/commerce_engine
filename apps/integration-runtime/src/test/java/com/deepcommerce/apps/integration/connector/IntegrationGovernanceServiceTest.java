package com.deepcommerce.apps.integration.connector;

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
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IntegrationGovernanceServiceTest {

    @Mock ConnectorRepository connectorRepository;
    @Mock ConnectorInstanceRepository instanceRepository;
    @Mock MaisonConnectorBindingRepository bindingRepository;

    IntegrationGovernanceService service;
    Connector connector;
    ConnectorInstance instance;
    MaisonConnectorBinding binding;

    @BeforeEach
    void setUp() {
        service = new IntegrationGovernanceService(connectorRepository, instanceRepository, bindingRepository);
        ReflectionTestUtils.setField(service, "simulatorAllowed", true);
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());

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

    @Test
    void landscapeExposesAuthorizedBindingAndSimulatedSource() {
        when(bindingRepository.findByTenantIdAndMaisonId("maison-a", "maison-a")).thenReturn(List.of(binding));
        when(connectorRepository.findAllByOrderByTypeAscNameAsc()).thenReturn(List.of(connector));
        when(instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc("oms-baison"))
            .thenReturn(Optional.of(instance));

        List<Map<String, Object>> rows = service.landscape();
        assertEquals(1, rows.size());
        Map<String, Object> view = rows.get(0);
        assertEquals("oms-baison", view.get("connectorId"));
        assertEquals(true, view.get("authorized"));
        assertEquals(true, view.get("bound"));
        assertEquals(true, view.get("simulated"));
        assertEquals("non-prod", view.get("environment"));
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
        assertEquals("OMS-Baison", result.get("connectorName"));
        ArgumentCaptor<Connector> saved = ArgumentCaptor.forClass(Connector.class);
        verify(connectorRepository).save(saved.capture());
        assertEquals(false, saved.getValue().getLastOperationSuccess());
        assertEquals("availability", saved.getValue().getLastOperationAction());
    }

    @Test
    void simulatorIsRejectedWhenDisabledByConfiguration() {
        ReflectionTestUtils.setField(service, "simulatorAllowed", false);
        DcException error = assertThrows(DcException.class,
            () -> service.queryAvailability(Map.of("sku", "RING-001", "simulateResult", "timeout")));
        assertEquals("Simulator is disabled in this environment", error.getMessage());
    }

    @Test
    void switchOmsUpdatesMaisonBinding() {
        when(connectorRepository.findById("oms-baozun")).thenReturn(Optional.of(connector));
        when(instanceRepository.findFirstByConnectorIdOrderByEnvironmentAsc("oms-baozun"))
            .thenReturn(Optional.of(instance));
        when(bindingRepository.findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms"))
            .thenReturn(Optional.of(binding));

        Map<String, Object> result = service.switchOms("oms-baozun");

        assertEquals("oms-baozun", result.get("connectorId"));
        assertEquals("oms-baozun", binding.getConnectorId());
        verify(bindingRepository).save(binding);
        verify(connectorRepository).save(connector);
        assertEquals("switch", connector.getLastOperationAction());
    }
}
