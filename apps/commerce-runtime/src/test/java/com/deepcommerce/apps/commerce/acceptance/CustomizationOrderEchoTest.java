package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.ownership.ScopedCommandReceiptRepository;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLink;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLinkRepository;
import com.deepcommerce.apps.commerce.quote.Quote;
import com.deepcommerce.apps.commerce.quote.QuoteLine;
import com.deepcommerce.apps.commerce.quote.QuoteLineRepository;
import com.deepcommerce.apps.commerce.quote.QuoteRepository;
import com.deepcommerce.apps.commerce.quote.RuntimePolicyService;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * R2.6 order-response echo: customization persisted on the consumed quote/quote lines
 * is surfaced in the order read model without touching order-service tables.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CustomizationOrderEchoTest {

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
    @Mock RuntimePolicyService runtimePolicyService;

    CommerceOrderAcceptanceService service;
    TransactionScope scope;

    @BeforeEach
    void setUp() {
        service = new CommerceOrderAcceptanceService(orderRepository, orderItemRepository,
            ownershipOperations, receipts, outboxWriter, new ObjectMapper(),
            quoteRepository, quoteLineRepository, orderQuoteLinkRepository, traceService,
            riskGateService, riskDecisionRepository, runtimePolicyService);
        scope = TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build();

        Order order = new Order();
        order.setId(1L);
        order.setOrderNo("ORD-1");
        order.setStatus("DRAFT");
        order.setRiskDecision("PASS");
        order.setCurrency("CNY");
        order.setTotalAmount(new BigDecimal("398.00"));
        when(orderRepository.findByOrderNo("ORD-1")).thenReturn(Optional.of(order));

        OrderOwnership ownership = new OrderOwnership();
        ownership.setOrderNo("ORD-1");
        ownership.setTenantId("maison-a");
        ownership.setMaisonId("maison-a");
        when(ownershipOperations.findOrderByNumber("ORD-1")).thenReturn(Optional.of(ownership));

        OrderQuoteLink link = new OrderQuoteLink();
        link.setTenantId("maison-a");
        link.setOrderNo("ORD-1");
        link.setQuoteNo("QTE-1");
        when(orderQuoteLinkRepository.findByTenantIdAndOrderNo("maison-a", "ORD-1"))
            .thenReturn(Optional.of(link));

        Quote quote = new Quote();
        quote.setId(5L);
        quote.setQuoteNo("QTE-1");
        quote.setTenantId("maison-a");
        quote.setCurrency("CNY");
        quote.setTotalAmount(new BigDecimal("398.00"));
        quote.setCustomizationJson("{\"giftWrap\":\"gold\"}");
        when(quoteRepository.findByTenantIdAndQuoteNo("maison-a", "QTE-1")).thenReturn(Optional.of(quote));

        QuoteLine quoteLine = new QuoteLine();
        quoteLine.setQuoteId(5L);
        quoteLine.setLineId("line-1");
        quoteLine.setSku("SKU-1");
        quoteLine.setCustomizationJson("{\"engraving\":\"AB\"}");
        when(quoteLineRepository.findByQuoteId(5L)).thenReturn(List.of(quoteLine));

        OrderItem item = new OrderItem();
        item.setOrderId(1L);
        item.setLineId("order-line-1");
        item.setSkuId("SKU-1");
        item.setQty(2);
        item.setPriceSnapshot(new BigDecimal("199.00"));
        item.setLineTotal(new BigDecimal("398.00"));
        item.setCurrency("CNY");
        item.setQuoteLineId("line-1");
        when(orderItemRepository.findByOrderId(1L)).thenReturn(List.of(item));
        when(riskDecisionRepository.findFirstByTenantIdAndOrderNoOrderByIdDesc("maison-a", "ORD-1"))
            .thenReturn(Optional.empty());
    }

    @Test
    void orderReadModelEchoesQuoteAndLineCustomization() {
        Map<String, Object> view = service.readOrder(scope, "ORD-1");
        assertEquals(Map.of("giftWrap", "gold"), view.get("customization"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) view.get("items");
        assertEquals(Map.of("engraving", "AB"), items.get(0).get("customization"));
    }

    @Test
    void orderWithoutCustomizationKeepsLegacyResponseShape() {
        Quote plain = quoteRepository.findByTenantIdAndQuoteNo("maison-a", "QTE-1").orElseThrow();
        plain.setCustomizationJson(null);
        QuoteLine plainLine = quoteLineRepository.findByQuoteId(5L).get(0);
        plainLine.setCustomizationJson(null);

        Map<String, Object> view = service.readOrder(scope, "ORD-1");
        assertFalse(view.containsKey("customization"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) view.get("items");
        assertFalse(items.get(0).containsKey("customization"));
    }
}
