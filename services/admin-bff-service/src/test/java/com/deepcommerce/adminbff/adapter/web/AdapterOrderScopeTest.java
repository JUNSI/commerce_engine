package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.DataPermissionService;
import com.deepcommerce.adminbff.domain.adapter.*;
import com.deepcommerce.adminbff.domain.entity.OrderEntity;
import com.deepcommerce.adminbff.domain.entity.OrderRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdapterOrderScopeTest {
    @Mock OrderRepository orders;
    @Mock AdapterRepository adapters;
    @Mock AdapterInterfaceRepository interfaces;
    @Mock FieldMappingRepository mappings;
    @Mock OmsSyncRecordRepository sync;
    @Mock CallLogRepository logs;
    @Mock MessageSource messages;
    @Spy DataPermissionService permissions = new DataPermissionService();
    @Spy FieldMappingTransformer transformer = new FieldMappingTransformer();
    @Spy ObjectMapper mapper = new ObjectMapper();
    @InjectMocks AdapterProxyController controller;
    private static final Map<String, Object> BODY = Map.of("orderNo", "ORD-A", "channel", "WEB");

    @BeforeEach
    void setup() {
        UserContext.set(UserContext.builder().userId("operator").channelScope(Set.of("WEB")).build());
    }

    @AfterEach
    void clear() {
        UserContext.clear();
        TraceContext.clear();
    }

    private OrderEntity order(String number, String channel) {
        var row = new OrderEntity();
        row.setOrderNo(number);
        row.setChannel(channel);
        return row;
    }

    private void submit(boolean cancel, Map<String, Object> body) {
        if (cancel) controller.cancelOrder("vendor", body);
        else controller.handoffOrder("vendor", body);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void inaccessibleOrdersNeverReachAdapter(boolean cancel) {
        when(orders.findByOrderNo("ORD-A")).thenReturn(Optional.empty())
                .thenReturn(Optional.of(order("ORD-A", "OTHER")))
                .thenReturn(Optional.of(order("ORD-A", null)))
                .thenReturn(Optional.of(order("ord-a", "WEB")))
                .thenReturn(Optional.of(order("ORD-A", "WEB")));
        for (int i = 0; i < 5; i++) {
            if (i == 4) UserContext.clear();
            assertThatThrownBy(() -> submit(cancel, BODY))
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        }
        verify(orders, times(5)).findByOrderNo("ORD-A");
        verifyNoInteractions(adapters, interfaces, logs, sync, mappings);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void invalidOrderNumberRejectedBeforeLookup(boolean cancel) {
        for (Object invalid : List.of("", " ", 123)) {
            assertThatThrownBy(() -> submit(cancel, Map.of("orderNo", invalid)))
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        }
        verifyNoInteractions(orders, adapters, logs, sync);
    }

    @ParameterizedTest
    @CsvSource({"200,200,SUCCESS,CANCELLED", "200,503,SUCCESS,SUCCESS", "503,503,FAILED,FAILED"})
    void scopedHandoffAndCancelPreserveOriginalNumberAndFailureState(
            int handoffStatus, int cancelStatus, String before, String after) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        List<String> received = new CopyOnWriteArrayList<>();
        server.createContext("/orders/", exchange -> {
            try (exchange) {
                var body = new ObjectMapper().readTree(exchange.getRequestBody());
                received.add(exchange.getRequestURI().getPath() + ":" + body.path("orderNo").asText());
                exchange.sendResponseHeaders(exchange.getRequestURI().getPath().equals("/orders/handoff")
                        ? handoffStatus : cancelStatus, -1);
            }
        });
        server.start();
        try {
            var adapter = new Adapter();
            adapter.setEndpointUrl("http://127.0.0.1:" + server.getAddress().getPort());
            when(adapters.findByVendor("vendor")).thenReturn(Optional.of(adapter));
            when(orders.findByOrderNo("ORD-A")).thenReturn(Optional.of(order("ORD-A", "WEB")));
            var handoff = controller.handoffOrder("vendor", BODY);
            assertThat(handoff.getData()).containsEntry("success", handoffStatus == 200);
            var push = org.mockito.ArgumentCaptor.forClass(OmsSyncRecord.class);
            verify(sync).save(push.capture());
            var row = push.getValue();
            assertThat(row.getStatus()).isEqualTo(before);
            var unrelated = new OmsSyncRecord();
            unrelated.setOrderNo("ORD-B");
            unrelated.setVendor("vendor");
            unrelated.setStatus("SUCCESS");
            if (cancelStatus == 200) when(sync.findByVendor("vendor")).thenReturn(List.of(row, unrelated));
            var result = controller.cancelOrder("vendor", BODY);
            assertThat(result.getData()).containsEntry("success", cancelStatus == 200);
            assertThat(received).containsExactly("/orders/handoff:ORD-A", "/orders/cancel:ORD-A");
            assertThat(row.getStatus()).isEqualTo(after);
            assertThat(unrelated.getStatus()).isEqualTo("SUCCESS");
            verify(sync, times(cancelStatus == 200 ? 2 : 1)).save(row);
            if (cancelStatus != 200) verify(sync, never()).findByVendor(anyString());
        } finally {
            server.stop(0);
        }
    }
}
