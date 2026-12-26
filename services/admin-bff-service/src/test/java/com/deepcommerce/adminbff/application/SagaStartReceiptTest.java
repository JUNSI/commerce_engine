package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.entity.OrderEntity;
import com.deepcommerce.adminbff.domain.entity.OrderRepository;
import com.deepcommerce.adminbff.domain.entity.SagaInstance;
import com.deepcommerce.adminbff.domain.entity.SagaInstanceRepository;
import com.deepcommerce.adminbff.domain.order.OrderStateMachine;
import com.deepcommerce.adminbff.infrastructure.client.SagaOrchestratorClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SagaStartReceiptTest {
    @Mock OrderRepository orders;
    @Mock SagaInstanceRepository instances;
    @Spy OrderStateMachine states = new OrderStateMachine();
    @Spy SagaOrchestratorClient client = new SagaOrchestratorClient(WebClient.builder());
    @InjectMocks SagaService service;

    private static final String RECEIPT = """
            {"data":{"sagaId":31,"sagaKey":"place-order-abc","type":"place-order",
            "status":"IN_PROGRESS","dryRun":false},"traceId":"abc"}
            """;
    private final List<String> calls = new CopyOnWriteArrayList<>();
    private volatile String response = RECEIPT;
    private volatile int status = 200;
    private HttpServer server;
    private final OrderEntity order = new OrderEntity();

    @BeforeEach
    void setup() throws Exception {
        order.setId(91L);
        order.setOrderNo("ORD-91");
        order.setStatus("DELIVERED");
        when(orders.findById(91L)).thenReturn(Optional.of(order));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/sagas", exchange -> {
            try (exchange) {
                calls.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                        + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        ReflectionTestUtils.setField(client, "sagaOrchestratorUrl", "http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    @ParameterizedTest
    @CsvSource({"place-order,IN_PROGRESS", "cancel-order,PENDING", "return-refund,PAUSED", "exchange-order,COMPLETED"})
    void storesOnlyActualOrchestratorIdentityAndState(String type, String state) throws Exception {
        response = RECEIPT.replace("place-order", type).replace("31", "4294967297").replace("IN_PROGRESS", state);
        when(instances.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        SagaInstance saved = start(type);
        verify(instances).save(saved);
        assertThat(saved.getOrchestratorSagaId()).isEqualTo("4294967297");
        assertThat(saved.getStatus()).isEqualTo(state);
        assertThat(saved.getOrderNo()).isEqualTo("ORD-91");
        assertThat(saved.getSagaType()).isEqualTo(type);
        assertThat(calls).hasSize(1);
        assertThat(calls.get(0)).startsWith("POST /api/v1/sagas ");
        var request = new ObjectMapper().readTree(calls.get(0).split(" ", 3)[2]);
        assertThat(request.path("type").asText()).isEqualTo(type);
        assertThat(request.at("/payload/orderId").asLong()).isEqualTo(91);
        assertThat(request.at("/payload/orderNo").asText()).isEqualTo("ORD-91");
        if (!type.equals("place-order")) {
            assertThat(request.at("/payload/reason").asText()).isEqualTo("reason");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "{\"data\":[]}", "{\"data\":{}}", "broken",
            "31=>0", "31=>-1", "31=>null", "31=>31.5", "31=>\"31\"", "31=>9223372036854775808",
            "false=>true", "false=>null", "place-order-abc=> ", "place-order=>exchange-order", "IN_PROGRESS=>UNKNOWN"})
    void badOrSimulatedReceiptNeverCreatesLocalSaga(String input) {
        String[] parts = input.split("=>", 2);
        response = parts.length == 2 ? RECEIPT.replace(parts[0], parts[1]) : input;
        rejected(503);
        assertThat(calls).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"302,503", "403,403", "409,409", "422,422", "500,503"})
    void upstreamFailuresAreNotRetriedOrDisclosed(int upstream, int expected) {
        status = upstream;
        if (upstream >= 400) response = "private upstream detail";
        rejected(expected);
        assertThat(calls).hasSize(1);
    }

    private SagaInstance start(String type) {
        return switch (type) {
            case "cancel-order" -> {
                order.setStatus("CONFIRMED");
                yield service.startCancelSaga(91L, "reason");
            }
            case "return-refund" -> service.startReturnSaga(91L, "reason");
            case "exchange-order" -> service.startExchangeSaga(91L, "reason");
            case "place-order" -> service.startOrderSaga(91L);
            default -> throw new AssertionError(type);
        };
    }

    @ParameterizedTest
    @ValueSource(strings = {"cancel-order", "return-refund", "exchange-order"})
    void otherFlowsRejectCheckoutReceipt(String type) {
        // The upstream replied with a valid receipt for a different command.
        var failure = assertThrows(ResponseStatusException.class, () -> start(type));
        assertThat(failure.getStatusCode().value()).isEqualTo(503);
        assertThat(calls).hasSize(1);
        verify(instances, never()).save(any());
        verify(orders, never()).save(any());
    }

    @Test
    void unreachableOrchestratorCannotCreateLocalSaga() {
        server.stop(0);
        server = null;
        rejected(503);
        assertThat(calls).isEmpty();
    }

    @Test
    void activeRemoteSagaPreventsSecondCheckout() {
        when(instances.findByOrderNoAndStatusIn(eq("ORD-91"), argThat(statuses ->
                statuses.containsAll(List.of("IN_PROGRESS", "PAUSED", "RUNNING", "PENDING",
                        "WAITING_CALLBACK", "PAUSED_REVIEW", "COMPENSATING")))))
                .thenReturn(Optional.of(new SagaInstance()));
        rejected(409);
        assertThat(calls).isEmpty();
    }

    private void rejected(int expected) {
        var failure = assertThrows(ResponseStatusException.class, () -> service.startOrderSaga(91L));
        assertThat(failure.getStatusCode().value()).isEqualTo(expected);
        assertThat(failure.getMessage()).doesNotContain("private upstream detail");
        verify(instances, never()).save(any());
        verify(orders, never()).save(any());
    }
}
