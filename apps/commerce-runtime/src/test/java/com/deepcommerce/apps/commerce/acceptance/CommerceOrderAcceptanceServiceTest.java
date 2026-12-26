package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.ownership.ScopedCommandReceiptRepository;
import com.deepcommerce.apps.commerce.ownership.ScopedCommandReceipts;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLinkRepository;
import com.deepcommerce.apps.commerce.quote.QuoteLineRepository;
import com.deepcommerce.apps.commerce.quote.QuoteRepository;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class CommerceOrderAcceptanceServiceTest {

    @Mock OrderRepository orderRepository;
    @Mock OrderItemRepository orderItemRepository;
    @Mock CommerceOwnershipOperations ownershipOperations;
    @Mock ScopedCommandReceiptRepository receipts;
    @Mock OutboxWriter outboxWriter;
    @Mock QuoteRepository quoteRepository;
    @Mock QuoteLineRepository quoteLineRepository;
    @Mock OrderQuoteLinkRepository orderQuoteLinkRepository;
    @Mock TraceService traceService;
    @Mock RiskGateService riskGateService;
    @Mock OrderRiskDecisionRepository riskDecisionRepository;
    @Mock com.deepcommerce.apps.commerce.quote.RuntimePolicyService runtimePolicyService;

    CommerceOrderAcceptanceService service;
    CommerceIdentityVerifier.Caller caller;

    @BeforeEach
    void setUp() {
        service = new CommerceOrderAcceptanceService(orderRepository, orderItemRepository,
            ownershipOperations, receipts, outboxWriter, new ObjectMapper(),
            quoteRepository, quoteLineRepository, orderQuoteLinkRepository, traceService,
            riskGateService, riskDecisionRepository, runtimePolicyService);
        lenient().when(riskGateService.assess(any(), any(), any(), any()))
            .thenReturn(new RiskGateService.Assessment(RiskGateService.PASS, "TEST_RISK_SIMULATOR", "ok", true));
        lenient().when(riskDecisionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        caller = new CommerceIdentityVerifier.Caller("maison-a", CommerceIdentityVerifier.Kind.SERVICE,
            "ce-local-dev", "commerce-api", "svc-1", false);
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("a").build());
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private CheckoutOrderInput input(String sku) {
        return new CheckoutOrderInput("WEB", "STORE-1", "cny", "12",
            List.of(new CheckoutOrderInput.LineItem(sku, 2, new BigDecimal("10.00"))));
    }

    @Test
    void acceptsOrderAndWritesOwnershipAndOutbox() {
        when(receipts.findByTenantIdAndCommandIdAndCommandType(any(), any(), any())).thenReturn(Optional.empty());
        when(orderRepository.save(any())).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(99L);
            return o;
        });
        when(receipts.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        Order order = service.accept(caller, input("SKU-1"), "key-1");

        assertEquals(99L, order.getId());
        assertEquals(new BigDecimal("20.00"), order.getTotalAmount());
        assertEquals("CNY", order.getCurrency());
        verify(orderItemRepository).saveAll(anyList());
        verify(ownershipOperations).saveNewOrder(eq(99L), eq(order.getOrderNo()), any(TransactionScope.class));
        verify(outboxWriter).enqueue(eq("order"), eq(order.getOrderNo()), eq("order.created.v1"), anyString(), eq("order.events"));
    }

    @Test
    void replaysSameKeySameContentAndRejectsDifferentContent() {
        Order existing = new Order();
        existing.setId(7L);
        existing.setOrderNo("ORD-EXISTING");
        ScopedCommandReceipts receipt = new ScopedCommandReceipts();
        receipt.setTenantId("maison-a");
        receipt.setCommandId("key-1");
        receipt.setCommandType("CREATE_ORDER");
        receipt.setOrderNo("ORD-EXISTING");
        CheckoutOrderInput requested = input("SKU-1");
        receipt.setRequestHash(org.springframework.test.util.ReflectionTestUtils.invokeMethod(service, "hashRequest", requested, null));

        when(receipts.findByTenantIdAndCommandIdAndCommandType("maison-a", "key-1", "CREATE_ORDER"))
            .thenReturn(Optional.of(receipt));
        when(orderRepository.findByOrderNo("ORD-EXISTING")).thenReturn(Optional.of(existing));

        Order replay = service.accept(caller, requested, "key-1");
        assertEquals("ORD-EXISTING", replay.getOrderNo());
        verify(orderRepository, never()).save(any());

        assertThrows(DcException.class, () -> service.accept(caller, input("SKU-2"), "key-1"));
    }

    @Test
    void rejectsTenantMismatchAndInvalidInput() {
        CommerceIdentityVerifier.Caller other = new CommerceIdentityVerifier.Caller("maison-b",
            CommerceIdentityVerifier.Kind.SERVICE, "ce-local-dev", "commerce-api", "svc-1", false);
        assertThrows(DcException.class, () -> service.accept(other, input("SKU-1"), "k"));
        assertThrows(DcException.class, () -> service.accept(caller,
            new CheckoutOrderInput("WEB", "S", "CNY", "1", List.of()), "k2"));
    }

    @Test
    void crmIdentityRejectionFailsClosedBeforeOrderIsSaved() {
        com.deepcommerce.apps.commerce.fulfillment.CommerceIntegrationClient integrationClient =
            Mockito.mock(com.deepcommerce.apps.commerce.fulfillment.CommerceIntegrationClient.class);
        ReflectionTestUtils.setField(service, "crmIdentityVerifyEnabled", true);
        ReflectionTestUtils.setField(service, "commerceIntegrationClient", integrationClient);
        when(integrationClient.crmIdentityVerify(any(), any(), anyString()))
            .thenReturn(java.util.Map.of("verified", false, "reason", "not found in CRM"));
        DcException ex = assertThrows(DcException.class, () -> service.accept(caller, input("SKU-1"), "crm-reject"));
        assertEquals(com.deepcommerce.platform.error.DcErrorCode.DETECTION_RISK_REJECT, ex.getErrorCode());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void crmIdentitySuccessRecordsFactOnOrder() {
        com.deepcommerce.apps.commerce.fulfillment.CommerceIntegrationClient integrationClient =
            Mockito.mock(com.deepcommerce.apps.commerce.fulfillment.CommerceIntegrationClient.class);
        ReflectionTestUtils.setField(service, "crmIdentityVerifyEnabled", true);
        ReflectionTestUtils.setField(service, "commerceIntegrationClient", integrationClient);
        when(integrationClient.crmIdentityVerify(any(), any(), anyString()))
            .thenReturn(java.util.Map.of("verified", true, "identityId", "CRM-ID-1"));
        when(receipts.findByTenantIdAndCommandIdAndCommandType(any(), any(), any())).thenReturn(Optional.empty());
        when(orderRepository.save(any())).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId(77L);
            return o;
        });
        when(receipts.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        Order order = service.accept(caller, input("SKU-1"), "crm-ok");

        assertEquals(Boolean.TRUE, order.getCrmIdentityVerified());
        assertEquals("CRM-ID-1", order.getCrmIdentityId());
    }
}
