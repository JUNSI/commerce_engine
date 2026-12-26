package com.deepcommerce.apps.commerce.rma;

import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.ownership.OrderOwnership;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RmaServiceTest {

    @Mock ReturnCaseRepository repository;
    @Mock OrderRepository orderRepository;
    @Mock OrderOwnershipRepository ownershipRepository;
    @Mock OutboxWriter outboxWriter;
    @Mock TraceService traceService;

    RmaService service;
    AtomicReference<ReturnCase> stored = new AtomicReference<>();
    AtomicLong ids = new AtomicLong(1);
    AtomicReference<String> refundBody = new AtomicReference<>();
    AtomicReference<String> queryBody = new AtomicReference<>();
    AtomicReference<Integer> refundStatus = new AtomicReference<>(200);
    AtomicReference<String> lastPath = new AtomicReference<>();
    HttpServer paymentServer;

    @BeforeEach
    void setUp() throws Exception {
        service = new RmaService(repository, orderRepository, ownershipRepository, outboxWriter,
            new ObjectMapper(), traceService);
        ReflectionTestUtils.setField(service, "rmaEnabled", true);
        TransactionScopeContext.set(TransactionScope.builder()
            .tenantId("maison-a").maisonId("maison-a").marketId("cn").sellingEntityId("SE-1").build());

        Order order = new Order();
        order.setId(77L);
        order.setOrderNo("ORD-1");
        order.setStatus("CONFIRMED");
        order.setRiskDecision("PASS");
        order.setTotalAmount(new BigDecimal("100.00"));
        order.setCurrency("CNY");
        order.setCustomerId(313L);
        when(orderRepository.findByOrderNo("ORD-1")).thenReturn(Optional.of(order));
        OrderOwnership ownership = new OrderOwnership();
        ownership.setOrderNo("ORD-1");
        ownership.setTenantId("maison-a");
        ownership.setMaisonId("maison-a");
        ownership.setMarketId("cn");
        ownership.setSellingEntityId("SE-1");
        when(ownershipRepository.findByOrderNo("ORD-1")).thenReturn(Optional.of(ownership));

        when(repository.save(any())).thenAnswer(inv -> {
            ReturnCase rma = inv.getArgument(0);
            if (rma.getId() == null) rma.setId(ids.getAndIncrement());
            if (rma.getCreatedAt() == null) rma.setCreatedAt(LocalDateTime.now());
            rma.setUpdatedAt(LocalDateTime.now());
            stored.set(rma);
            return rma;
        });
        when(repository.findById(any())).thenAnswer(inv ->
            stored.get() != null && stored.get().getId().equals(inv.getArgument(0))
                ? Optional.of(stored.get()) : Optional.empty());
        when(repository.findByTenantIdAndIdempotencyKey(any(), any())).thenAnswer(inv ->
            stored.get() != null && inv.getArgument(1).equals(stored.get().getIdempotencyKey())
                ? Optional.of(stored.get()) : Optional.empty());
        when(repository.findByTenantIdAndOrderNoOrderByCreatedAtDesc(any(), any())).thenAnswer(inv ->
            stored.get() == null ? List.of() : List.of(stored.get()));

        refundBody.set("{\"data\":{\"refundNo\":\"PREF-1\",\"status\":\"SUCCEEDED\",\"amount\":100.00,\"currency\":\"CNY\"}}");
        queryBody.set("{\"data\":{\"refundNo\":\"PREF-1\",\"status\":\"SUCCEEDED\"}}");
        paymentServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        paymentServer.createContext("/", exchange -> {
            lastPath.set(exchange.getRequestURI().getPath());
            byte[] body = (exchange.getRequestURI().getPath().contains("/query")
                ? queryBody.get() : refundBody.get()).getBytes(StandardCharsets.UTF_8);
            int status = refundStatus.get();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        paymentServer.start();
        ReflectionTestUtils.setField(service, "paymentUrl",
            "http://127.0.0.1:" + paymentServer.getAddress().getPort());
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
        if (paymentServer != null) paymentServer.stop(0);
    }

    private RmaService.CreateCommand createCommand(String amount) {
        return new RmaService.CreateCommand("ORD-1", "RETURN", "Size issue",
            new BigDecimal(amount), "CNY", "idem-1");
    }

    private ReturnCase createAndInspect() {
        var created = service.create(createCommand("100.00"));
        Long id = ((Number) created.get("id")).longValue();
        service.approve(id);
        service.schedulePickup(id, "TRK-1");
        service.receive(id);
        service.inspect(id, "PASS", "ok");
        return stored.get();
    }

    @Test
    void fullRmaLifecycleRefundsOnlyThroughPaymentRuntime() {
        var created = service.create(createCommand("100.00"));
        Long id = ((Number) created.get("id")).longValue();
        assertEquals("PENDING", created.get("status"));
        assertTrue(String.valueOf(created.get("returnNo")).startsWith("RMA-"));

        var replay = service.create(createCommand("100.00"));
        assertEquals(created.get("returnNo"), replay.get("returnNo"));
        assertEquals(1, ids.get() - 1);

        service.approve(id);
        service.schedulePickup(id, "TRK-1");
        service.receive(id);
        var inspected = service.inspect(id, "PASS", "ok");
        assertEquals("INSPECTED", inspected.get("status"));
        assertEquals("PASS", inspected.get("inspectionResult"));

        var refunded = service.refund(id, "success", "Bearer token");
        assertEquals("REFUNDED", refunded.get("status"));
        assertEquals("SUCCEEDED", refunded.get("refundStatus"));
        assertEquals("PREF-1", refunded.get("refundNo"));
        assertEquals("/api/v1/refunds", lastPath.get());
        verify(outboxWriter, atLeastOnce()).enqueue(eq("return"), anyString(), eq("order.return.created.v1"),
            anyString(), eq("order.events"));
        verify(outboxWriter).enqueue(eq("return"), anyString(), eq("order.return.refunded.v1"),
            anyString(), eq("order.events"));
        verify(traceService, atLeastOnce()).record(eq("maison-a"), eq("ORD-1"), eq("commerce-runtime"),
            eq("AfterSales"), anyString(), anyString(), anyString(), any());
    }

    @Test
    void unknownRefundStaysPendingAndQueryConverges() {
        ReturnCase rma = createAndInspect();
        refundBody.set("{\"data\":{\"refundNo\":\"PREF-U\",\"status\":\"UNKNOWN\"}}");
        var pending = service.refund(rma.getId(), "unknown", "Bearer token");
        assertEquals("REFUND_PENDING", pending.get("status"));
        assertEquals("UNKNOWN", pending.get("refundStatus"));

        queryBody.set("{\"data\":{\"refundNo\":\"PREF-U\",\"status\":\"SUCCEEDED\"}}");
        var resolved = service.queryRefund(rma.getId(), "success", "Bearer token");
        assertEquals("REFUNDED", resolved.get("status"));
        assertEquals("SUCCEEDED", resolved.get("refundStatus"));
        assertTrue(lastPath.get().endsWith("/api/v1/refunds/PREF-U/query"));
    }

    @Test
    void paymentRuntimeFailureLeavesInspectionStateForRetry() {
        ReturnCase rma = createAndInspect();
        refundStatus.set(409);
        refundBody.set("{\"code\":\"CONFLICT\",\"message\":\"Refund amount exceeds refundable amount\"}");
        DcException ex = assertThrows(DcException.class,
            () -> service.refund(rma.getId(), "success", "Bearer token"));
        assertTrue(ex.getMessage().contains("exceeds refundable"));
        assertEquals("INSPECTED", rma.getStatus());
        assertNull(rma.getRefundNo());
    }

    @Test
    void createValidatesOrderEligibilityScopeAmountAndOpenRma() {
        stored.set(null);
        Order draft = new Order();
        draft.setId(78L);
        draft.setOrderNo("ORD-DRAFT");
        draft.setStatus("DRAFT");
        draft.setTotalAmount(new BigDecimal("10.00"));
        draft.setCurrency("CNY");
        when(orderRepository.findByOrderNo("ORD-DRAFT")).thenReturn(Optional.of(draft));
        OrderOwnership draftOwnership = new OrderOwnership();
        draftOwnership.setOrderNo("ORD-DRAFT");
        draftOwnership.setTenantId("maison-a");
        draftOwnership.setMaisonId("maison-a");
        draftOwnership.setMarketId("cn");
        draftOwnership.setSellingEntityId("SE-1");
        when(ownershipRepository.findByOrderNo("ORD-DRAFT")).thenReturn(Optional.of(draftOwnership));
        DcException ineligible = assertThrows(DcException.class,
            () -> service.create(new RmaService.CreateCommand("ORD-DRAFT", "RETURN", "r",
                new BigDecimal("5.00"), "CNY", null)));
        assertTrue(ineligible.getMessage().contains("not eligible"));

        DcException excess = assertThrows(DcException.class,
            () -> service.create(createCommand("120.00")));
        assertTrue(excess.getMessage().contains("exceeds order total"));

        TransactionScopeContext.set(TransactionScope.builder()
            .tenantId("maison-b").maisonId("maison-b").build());
        assertThrows(DcException.class, () -> service.create(createCommand("10.00")));
        TransactionScopeContext.set(TransactionScope.builder()
            .tenantId("maison-a").maisonId("maison-a").marketId("cn").sellingEntityId("SE-1").build());

        service.create(createCommand("10.00"));
        DcException open = assertThrows(DcException.class,
            () -> service.create(new RmaService.CreateCommand("ORD-1", "RETURN", "another",
                new BigDecimal("10.00"), "CNY", "idem-other")));
        assertTrue(open.getMessage().contains("open RMA"));
    }

    @Test
    void disabledWorkflowRejectsTransitionsAndGroupScopeRejected() {
        ReflectionTestUtils.setField(service, "rmaEnabled", false);
        assertThrows(DcException.class, () -> service.create(createCommand("10.00")));
        TransactionScopeContext.set(TransactionScope.builder().tenantId("group").maisonId("group").build());
        ReflectionTestUtils.setField(service, "rmaEnabled", true);
        assertThrows(DcException.class, () -> service.create(createCommand("10.00")));
    }
}
