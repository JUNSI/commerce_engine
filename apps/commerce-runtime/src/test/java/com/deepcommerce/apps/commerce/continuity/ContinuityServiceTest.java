package com.deepcommerce.apps.commerce.continuity;

import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ContinuityServiceTest {

    @Mock ContinuityPendingRequestRepository repository;
    @Mock TraceService traceService;
    @Mock com.deepcommerce.apps.commerce.quote.RuntimePolicyService runtimePolicyService;

    ContinuityService service;

    @BeforeEach
    void setUp() {
        service = new ContinuityService(repository, traceService, new ObjectMapper(), runtimePolicyService);
        when(runtimePolicyService.requireActiveSnapshot(any())).thenReturn(new com.deepcommerce.apps.commerce.quote.RuntimePolicyService.Snapshot(
            "REL-TEST", "maison-a", "maison-a", null, null, "policy-hash", "{\"continuity\":{\"decisions\":{\"OUT_OF_STOCK\":\"EXPLICIT_REJECTION\",\"TIMEOUT\":\"TECHNICAL_TIMEOUT\",\"UNKNOWN\":\"UNKNOWN_OUTCOME\",\"AUTH_ERROR\":\"AUTH_OR_CONFIG_ERROR\",\"NORMAL\":\"ALLOW\"},\"allowedActions\":{\"OUT_OF_STOCK\":[\"SAVE_BASKET\",\"SELECT_ALTERNATIVE\",\"CONTACT_ASSOCIATE\"],\"TIMEOUT\":[\"SAVE_BASKET\",\"CREATE_PENDING_CONFIRMATION\",\"QUERY_ORIGINAL_REFERENCE\"],\"UNKNOWN\":[\"QUERY_ORIGINAL_REFERENCE\",\"SAVE_BASKET\",\"CREATE_PENDING_CONFIRMATION\"],\"AUTH_ERROR\":[\"RE_AUTHENTICATE\",\"CONTACT_SUPPORT\"],\"NORMAL\":[\"CONTINUE_CHECKOUT\"]},\"pendingConfirmation\":{\"OUT_OF_STOCK\":false,\"TIMEOUT\":true,\"UNKNOWN\":true,\"AUTH_ERROR\":false,\"NORMAL\":false},\"policyHardDenies\":[\"AUTH_ERROR\"],\"auditedRejects\":[\"OUT_OF_STOCK\"],\"inventoryPromise\":false,\"limits\":{\"maxPendingAmount\":100000,\"allowedOperations\":[\"CONTINUE\",\"CONTINUITY\"],\"allowedChannels\":[\"web\"]}}}",
            "{}", "sig", java.time.LocalDateTime.now().minusMinutes(1), java.time.LocalDateTime.now().plusHours(1),
            java.time.LocalDateTime.now(), "MANAGEMENT"));
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    @Test
    void distinguishesExplicitStockoutFromUnknownTimeoutWithoutInventoryPromise() {
        Map<String, Object> stockout = service.evaluate("OUT_OF_STOCK", Map.of());
        assertEquals("EXPLICIT_REJECTION", stockout.get("decision"));
        assertEquals(false, stockout.get("inventoryPromise"));
        assertEquals(false, stockout.get("requiresPendingConfirmation"));
        @SuppressWarnings("unchecked")
        List<String> stockActions = (List<String>) stockout.get("allowedActions");
        assertTrue(stockActions.contains("SAVE_BASKET"));

        Map<String, Object> timeout = service.evaluate("TIMEOUT", Map.of());
        assertEquals("TECHNICAL_TIMEOUT", timeout.get("decision"));
        assertEquals(true, timeout.get("requiresPendingConfirmation"));
        assertEquals(false, timeout.get("inventoryPromise"));

        Map<String, Object> unknown = service.evaluate("UNKNOWN", Map.of());
        assertEquals("UNKNOWN_OUTCOME", unknown.get("decision"));
        assertTrue(String.valueOf(unknown.get("message")).contains("do not repeat"));
    }

    @Test
    void persistsPendingRequestIdempotentlyAndKeepsContext() {
        ContinuityPendingRequest saved = new ContinuityPendingRequest();
        saved.setId(1L);
        saved.setRequestNo("PND-1");
        saved.setTenantId("maison-a");
        saved.setMaisonId("maison-a");
        saved.setFailureType("TIMEOUT");
        saved.setStatus("PENDING_CONFIRMATION");
        saved.setQuoteNo("QTE-1");
        saved.setIdempotencyKey("idem-1");
        saved.setAllowedActions("SAVE_BASKET,CREATE_PENDING_CONFIRMATION");
        saved.setDecisionJson("{\"decision\":\"TECHNICAL_TIMEOUT\"}");
        saved.setInputJson("{\"failureType\":\"TIMEOUT\"}");

        when(repository.findByTenantIdAndIdempotencyKey("maison-a", "idem-1"))
            .thenReturn(Optional.empty())
            .thenReturn(Optional.of(saved));
        when(repository.save(any())).thenReturn(saved);

        Map<String, Object> input = Map.of("failureType", "TIMEOUT", "quoteNo", "QTE-1", "idempotencyKey", "idem-1");
        Map<String, Object> first = service.createPending(input);
        Map<String, Object> second = service.createPending(input);

        assertEquals("PENDING_CONFIRMATION", first.get("status"));
        assertEquals("PND-1", first.get("requestNo"));
        assertEquals("PND-1", second.get("requestNo"));
        verify(repository, times(1)).save(any());
        verify(traceService, times(1)).record(eq("maison-a"), eq("QTE-1"), eq("commerce-runtime"),
            eq("Continuity"), eq("continuity"), eq("pending"), anyString(), anyMap());
    }
}
