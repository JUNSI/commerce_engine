package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLink;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLinkRepository;
import com.deepcommerce.apps.commerce.quote.Quote;
import com.deepcommerce.apps.commerce.quote.QuoteRepository;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CommerceLegacyOrderControllerRiskTest {

    @Mock CommerceIdentityVerifier identities;
    @Mock OrderRepository orderRepository;
    @Mock OrderItemRepository orderItemRepository;
    @Mock OrderOwnershipRepository orderOwnershipRepository;
    @Mock OutboxWriter outboxWriter;
    @Mock QuoteRepository quoteRepository;
    @Mock OrderQuoteLinkRepository orderQuoteLinkRepository;
    @Mock OrderRiskDecisionRepository riskDecisionRepository;

    CommerceLegacyOrderController controller;
    TransactionScope scope;
    Order order;
    Quote quote;
    OrderOwnership ownership;

    @BeforeEach
    void setUp() {
        controller = new CommerceLegacyOrderController(identities, orderRepository, orderItemRepository,
                orderOwnershipRepository, outboxWriter, new ObjectMapper(), quoteRepository,
                orderQuoteLinkRepository, riskDecisionRepository);
        scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a")
                .marketId("cn").sellingEntityId("SE-1").build();
        TransactionScopeContext.set(scope);

        order = new Order();
        order.setId(10L);
        order.setOrderNo("ORD-RISK-1");
        order.setStatus("PENDING_REVIEW");
        order.setRiskDecision("REVIEW");
        order.setTotalAmount(new java.math.BigDecimal("128000.00"));
        order.setCurrency("CNY");

        ownership = new OrderOwnership();
        ownership.setOrderNo("ORD-RISK-1");
        ownership.setTenantId("maison-a");
        ownership.setMaisonId("maison-a");
        ownership.setMarketId("cn");
        ownership.setSellingEntityId("SE-1");

        quote = new Quote();
        quote.setQuoteNo("QTE-RISK-1");
        quote.setTenantId("maison-a");
        quote.setStatus("PENDING_REVIEW");

        OrderQuoteLink link = new OrderQuoteLink();
        link.setTenantId("maison-a");
        link.setOrderNo("ORD-RISK-1");
        link.setQuoteNo("QTE-RISK-1");

        lenient().when(identities.authenticateService(anyString())).thenReturn(
                new CommerceIdentityVerifier.Caller("maison-a", CommerceIdentityVerifier.Kind.SERVICE,
                        "ce-local-dev", "commerce-api", "svc-1", false));
        lenient().when(orderRepository.findById(10L)).thenReturn(Optional.of(order));
        lenient().when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(orderOwnershipRepository.findByOrderNo("ORD-RISK-1")).thenReturn(Optional.of(ownership));
        lenient().when(orderQuoteLinkRepository.findByTenantIdAndOrderNo("maison-a", "ORD-RISK-1"))
                .thenReturn(Optional.of(link));
        lenient().when(quoteRepository.findByQuoteNo("QTE-RISK-1")).thenReturn(Optional.of(quote));
        lenient().when(riskDecisionRepository.save(any(OrderRiskDecision.class)))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    @Test
    @SuppressWarnings("unchecked")
    void marketplaceSyncedOrderCannotBeConfirmedOrCancelledHere() {
        order.setStatus("DRAFT");
        order.setRiskDecision("PASS");
        order.setChannel("tmall");
        order.setSourceSystem("TMALL_BQHUB");

        ResponseEntity<?> confirm = controller.confirm(10L, "Bearer token");
        assertEquals(403, confirm.getStatusCode().value());
        assertEquals("FORBIDDEN", ((Map<String, Object>) confirm.getBody()).get("code"));

        ResponseEntity<?> cancel = controller.cancel(10L, Map.of("reason", "test"), "Bearer token");
        assertEquals(403, cancel.getStatusCode().value());
        assertEquals("FORBIDDEN", ((Map<String, Object>) cancel.getBody()).get("code"));
        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void manualAcceptNormalizesToPassReleasesOrderAndConsumesQuote() throws Exception {
        ResponseEntity<?> response = controller.riskDecision(10L,
                Map.of("decision", "MANUALACCEPT", "reason", "manual review verified"), "Bearer token");

        assertEquals(200, response.getStatusCode().value());
        assertEquals("PASS", order.getRiskDecision());
        assertEquals("DRAFT", order.getStatus());
        assertEquals("CONSUMED", quote.getStatus());

        ArgumentCaptor<OrderRiskDecision> fact = ArgumentCaptor.forClass(OrderRiskDecision.class);
        verify(riskDecisionRepository).save(fact.capture());
        assertEquals("PASS", fact.getValue().getDecision());
        assertEquals("MANUAL_REVIEW", fact.getValue().getProvider());
        assertFalse(fact.getValue().getSimulated());
        verify(outboxWriter).enqueue(eq("order"), eq("ORD-RISK-1"), eq("order.risk.released.v1"), anyString(), eq("order.events"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectRequiresReasonAndIsBlockedOnTerminalOrder() {
        ResponseEntity<?> missingReason = controller.riskDecision(10L,
                Map.of("decision", "MANUALREJECT"), "Bearer token");
        assertEquals(400, missingReason.getStatusCode().value());
        assertEquals("INVALID_REQUEST", ((Map<String, Object>) missingReason.getBody()).get("code"));

        order.setStatus("COMPLETED");
        ResponseEntity<?> terminal = controller.riskDecision(10L,
                Map.of("decision", "PASS"), "Bearer token");
        assertEquals(409, terminal.getStatusCode().value());
        assertEquals("INVALID_STATE_TRANSITION", ((Map<String, Object>) terminal.getBody()).get("code"));
    }
}
