package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MarketplaceOrderSyncServiceTest {

    @Mock OrderRepository orderRepository;
    @Mock OrderItemRepository orderItemRepository;
    @Mock CommerceOwnershipOperations ownershipOperations;
    @Mock TraceService traceService;

    private TransactionScope scope() {
        return TransactionScope.builder()
            .tenantId("maison-a").maisonId("maison-a")
            .marketId("cn").sellingEntityId("SE-1").build();
    }

    private Map<String, Object> payload() {
        return Map.of(
            "externalOrderId", "TM-1",
            "orderNo", "TM-1",
            "channel", "tmall",
            "status", "PAID",
            "totalAmount", new BigDecimal("128000.00"),
            "currency", "CNY",
            "items", List.of(Map.of("sku", "RING-001", "name", "Ring", "quantity", 1, "unitPrice", 128000)));
    }

    @Test
    void createsReadOnlyMarketplaceOrderWithItemsAndOwnership() {
        MarketplaceOrderSyncService service = new MarketplaceOrderSyncService(
            orderRepository, orderItemRepository, ownershipOperations, traceService);
        when(orderRepository.findByOrderNo("TM-1")).thenReturn(Optional.empty());
        when(orderRepository.saveAndFlush(any(Order.class))).thenAnswer(inv -> {
            Order order = inv.getArgument(0);
            order.setId(11L);
            return order;
        });
        when(ownershipOperations.saveNewOrder(any(), any(), any(TransactionScope.class)))
            .thenAnswer(inv -> null);

        Map<String, Object> result = service.upsert(scope(), payload());
        assertEquals("TM-1", result.get("orderNo"));
        assertEquals("tmall", result.get("channel"));
        assertEquals("MARKETPLACE_SYNC", result.get("sourceSystem"));
        assertEquals("MARKETPLACE", result.get("channelGroup"));
        assertEquals(true, result.get("readOnly"));
        assertEquals(true, result.get("created"));
        verify(orderItemRepository).saveAll(argThat(items -> {
            List<?> list = (List<?>) items;
            return list.size() == 1;
        }));
        verify(ownershipOperations).saveNewOrder(11L, "TM-1", scope());
        verify(traceService).record(eq("maison-a"), eq("TM-1"), any(), any(), any(), any(), any(), any());
    }

    @Test
    void existingMarketplaceOrderIsIdempotentAndUpdatesStatus() {
        MarketplaceOrderSyncService service = new MarketplaceOrderSyncService(
            orderRepository, orderItemRepository, ownershipOperations, traceService);
        Order existing = new Order();
        existing.setId(5L);
        existing.setOrderNo("TM-1");
        existing.setChannel("tmall");
        existing.setSourceSystem("MARKETPLACE_SYNC");
        existing.setExternalOrderNumber("TM-1");
        existing.setStatus("PAID");
        when(orderRepository.findByOrderNo("TM-1")).thenReturn(Optional.of(existing));
        when(ownershipOperations.findOrderByNumber("TM-1"))
            .thenReturn(Optional.of(ownership("maison-a")));

        Map<String, Object> same = service.upsert(scope(), payload());
        assertEquals(false, same.get("created"));
        assertEquals(false, same.get("updated"));
        assertEquals(true, same.get("idempotent"));

        Map<String, Object> shipped = new java.util.LinkedHashMap<>(payload());
        shipped.put("status", "SHIPPED");
        Map<String, Object> updated = service.upsert(scope(), shipped);
        assertEquals(true, updated.get("updated"));
        assertEquals("SHIPPED", updated.get("status"));
        verify(orderRepository, times(1)).save(existing);
    }

    @Test
    void rejectsDtcChannelAndCrossTenantExistingOrder() {
        MarketplaceOrderSyncService service = new MarketplaceOrderSyncService(
            orderRepository, orderItemRepository, ownershipOperations, traceService);
        Map<String, Object> dtc = new java.util.LinkedHashMap<>(payload());
        dtc.put("channel", "web");
        DcException error = assertThrows(DcException.class, () -> service.upsert(scope(), dtc));
        assertEquals(DcErrorCode.INVALID_REQUEST, error.getErrorCode());
        assertTrue(error.getMessage().contains("marketplace"));

        Order existing = new Order();
        existing.setId(5L);
        existing.setOrderNo("TM-1");
        existing.setChannel("tmall");
        existing.setSourceSystem("MARKETPLACE_SYNC");
        existing.setStatus("PAID");
        when(orderRepository.findByOrderNo("TM-1")).thenReturn(Optional.of(existing));
        when(ownershipOperations.findOrderByNumber("TM-1"))
            .thenReturn(Optional.of(ownership("maison-b")));
        DcException cross = assertThrows(DcException.class, () -> service.upsert(scope(), payload()));
        assertEquals(DcErrorCode.FORBIDDEN, cross.getErrorCode());
    }

    private com.deepcommerce.order.domain.ownership.OrderOwnership ownership(String tenantId) {
        com.deepcommerce.order.domain.ownership.OrderOwnership ownership =
            new com.deepcommerce.order.domain.ownership.OrderOwnership();
        ownership.setTenantId(tenantId);
        ownership.setMaisonId(tenantId);
        ownership.setMarketId("cn");
        ownership.setSellingEntityId("SE-1");
        return ownership;
    }
}
