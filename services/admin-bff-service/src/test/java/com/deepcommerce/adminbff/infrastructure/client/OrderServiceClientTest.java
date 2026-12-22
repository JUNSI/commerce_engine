package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.adminbff.adapter.web.AdminController;
import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.infrastructure.metrics.BusinessMetrics;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
class OrderServiceClientTest {
    private static final String KEY = "01931c94-31fd-7890-a234-000000000031";
    private static final String ORDER = """
            {"code":"200","data":{"id":31,"orderNo":"ORIGINAL-31","status":"DRAFT"}}""";
    private record Request(String method, String path, String key, String channel, String body) {}
    private final LinkedBlockingQueue<Request> requests = new LinkedBlockingQueue<>();
    private final ObjectMapper json = new ObjectMapper();
    @Mock OrderAdminClient legacy;
    @Mock com.deepcommerce.adminbff.domain.entity.PaymentRepository payments;
    @Mock AuditService audit;
    @Mock BusinessMetrics metrics;
    @InjectMocks AdminController controller;
    @Spy private OrderServiceClient client = new OrderServiceClient(WebClient.builder());
    private HttpServer server;
    private volatile int status = 200;
    private volatile String response = ORDER;
    private volatile String secondResponse;
    private volatile int secondStatus = 200;
    private volatile boolean holdResponse;
    private final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                var headers = exchange.getRequestHeaders();
                requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                        headers.getFirst("Idempotency-Key"), headers.getFirst("X-Channel"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                if (holdResponse) {
                    try {
                        release.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return;
                }
                boolean second = secondResponse != null && requests.size() == 2;
                byte[] bytes = (second ? secondResponse : response).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(second ? secondStatus : status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        ReflectionTestUtils.setField(client, "orderServiceUrl", "http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stop() {
        release.countDown();
        server.stop(0);
    }

    private void fails(int expected, Runnable operation) {
        var failure = assertThrows(ResponseStatusException.class, operation::run);
        assertThat(failure.getStatusCode().value()).isEqualTo(expected);
        assertThat(failure.getMessage()).doesNotContain("private upstream detail");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "arbitrary"})
    void missingOrUnknownDecisionNeverReachesReturns(String value) {
        fails(400, () -> client.auditReturn(31L, value));
        assertThat(requests).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "first,second", "first\r\nsecond"})
    void noFabricatedOrAmbiguousCommandHeaders(String value) {
        fails(400, () -> client.createOrder(Map.of(), value, "WEB"));
        fails(400, () -> client.createOrder(Map.of(), KEY, value));
        assertThat(requests).isEmpty();
    }

    @Test
    void explicitRetryPreservesIdentityAndRequestWithoutAutomaticReplay() throws Exception {
        var intent = Map.<String, Object>of("items", List.of(Map.of("sku", "A", "quantity", 2)));
        status = 503;
        fails(503, () -> client.createOrder(intent, KEY, "RETAIL"));
        assertThat(requests).hasSize(1);
        status = 201;
        var replay = client.createOrder(intent, KEY, "RETAIL");
        assertThat(json.valueToTree(replay).at("/data/orderNo").asText()).isEqualTo("ORIGINAL-31");
        var first = requests.remove();
        assertThat(first).isEqualTo(requests.remove());
        assertThat(first.path()).isEqualTo("/api/v1/orders");
        assertThat(first.method()).isEqualTo("POST");
        assertThat(first.key()).isEqualTo(KEY);
        assertThat(first.channel()).isEqualTo("RETAIL");
        assertThat(json.readTree(first.body())).isEqualTo(json.valueToTree(intent));
        assertThat(requests).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404, 409, 422, 429, 500, 503})
    void preservesClientRejectionsAndNeverAcceptsAnErrorBody(int upstream) {
        status = upstream;
        response = "{\"message\":\"private upstream detail\"}";
        fails(upstream < 500 ? upstream : 503, () -> client.payOrder(31L));
        assertThat(requests).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "broken", "{}", "{\"code\":\"200\",\"data\":[]}",
            "{\"code\":\"200\",\"data\":{}}", "{\"code\":\"409\",\"data\":{\"id\":31,\"orderNo\":\"A\",\"status\":\"PAID\"}}"})
    void malformedOrRejectedSuccessResponseCannotConfirmAnOrder(String invalid) {
        response = invalid;
        fails(503, () -> client.confirmOrder(31L));
        assertThat(requests).hasSize(1);
    }

    @Test
    void paginationAndEligibilityRequireTheirOwnResponseShapes() {
        fails(503, () -> client.listOrders(2, 10, "PAID"));
        fails(503, () -> client.checkReplacementEligible(31L));
        response = "{\"code\":\"200\",\"data\":{\"content\":[],\"totalElements\":0}}";
        assertThat(client.listOrders(2, 10, "PAID")).containsKey("data");
        response = "{\"code\":\"200\",\"data\":{\"eligible\":false}}";
        assertThat(json.valueToTree(client.checkReplacementEligible(31L)).at("/data/eligible").booleanValue()).isFalse();
        assertThat(requests).extracting(Request::path).containsExactly(
                "/api/v1/orders?page=2&size=10&status=PAID", "/api/v1/orders/31/replacement/eligible",
                "/api/v1/orders?page=2&size=10&status=PAID", "/api/v1/orders/31/replacement/eligible");
    }

    @Test
    void explicitReturnDecisionIsPreserved() throws Exception {
        for (String decision : List.of("Approved", "Rejected")) {
            response = ORDER.replace("DRAFT", "Approved".equals(decision) ? "RETURNED" : "COMPLETED");
            client.auditReturn(31L, decision);
            var request = requests.remove();
            assertThat(request.path()).isEqualTo("/api/v1/orders/returns/31/audit");
            assertThat(json.readTree(request.body()).get("decision").asText()).isEqualTo(decision);
        }
    }

    @Test
    void paymentReceiptMustMatchOrderAndTransitionBeforeSuccessSideEffects() {
        response = "{\"code\":\"200\",\"data\":{\"id\":32,\"orderNo\":\"OTHER\",\"status\":\"PAID\"}}";
        fails(503, () -> client.payOrder(31L));
        response = ORDER;
        fails(503, () -> client.payOrder(31L));
        status = 409;
        fails(409, () -> client.payOrder(31L));
        org.mockito.Mockito.verifyNoInteractions(audit, metrics);
        status = 200;
        response = ORDER.replace("DRAFT", "PAID");
        assertThat(((Map<?, ?>) client.payOrder(31L).get("data")).get("orderNo")).isEqualTo("ORIGINAL-31");
        fails(409, () -> controller.payOrder(31L));
        org.mockito.Mockito.verifyNoInteractions(audit, metrics);
        assertThat(requests).hasSize(4);
    }

    @Test
    void logisticsAndReturnsUseTheCorrectOrderPathsAndStates() throws Exception {
        fails(400, () -> client.onLogisticsShipped(31L, " "));
        assertThat(requests).isEmpty();
        response = ORDER.replace("DRAFT", "ALLOCATED");
        controller.onOmsAllocated(31L);
        response = ORDER.replace("DRAFT", "SHIPPED");
        controller.onLogisticsShipped(31L, Map.of("trackingNo", "SHIP-31"));
        response = ORDER.replace("DRAFT", "DELIVERED");
        controller.onLogisticsDelivered(31L);
        response = ORDER.replace("DRAFT", "COMPLETED");
        controller.onOrderCompleted(31L);
        response = ORDER.replace("DRAFT", "RETURNING");
        controller.createReturn(31L, Map.of("items", List.of()));
        response = ORDER.replace("DRAFT", "RETURNED");
        controller.auditReturn(31L, Map.of("decision", "Approved"));
        response = ORDER.replace("DRAFT", "COMPLETED");
        controller.resetReturn(31L);
        assertThat(requests).extracting(Request::path).containsExactly(
                "/api/v1/orders/31/allocated", "/api/v1/orders/31/shipped", "/api/v1/orders/31/delivered",
                "/api/v1/orders/31/completed", "/api/v1/orders/31/returns", "/api/v1/orders/returns/31/audit",
                "/api/v1/orders/returns/31/reset");
        assertThat(requests).extracting(Request::method).containsOnly("POST");
        assertThat(json.readTree(requests.stream().skip(1).findFirst().orElseThrow().body())
                .get("trackingNo").asText()).isEqualTo("SHIP-31");
    }

    @Test
    void replacementsAndReshipsReturnNewIdentitiesButEditsCannotSwitchOrders() {
        response = "{\"code\":\"200\",\"data\":{\"id\":32,\"orderNo\":\"NEW\",\"status\":\"DRAFT\"}}";
        var items = Map.<String, Object>of("items", List.of(Map.of("sku", "A", "quantity", 1)));
        assertThat(controller.createReplacement(31L, items).getData().orderNo()).isEqualTo("NEW");
        assertThat(controller.createReship(31L, items).getData().orderNo()).isEqualTo("NEW");
        fails(503, () -> controller.stagedEdit(31L, items));
        fails(503, () -> client.getOrder(31L));
        assertThat(requests).extracting(Request::path).containsExactly(
                "/api/v1/orders/31/replacement", "/api/v1/orders/31/reship",
                "/api/v1/orders/31/staged-edit", "/api/v1/orders/31");
    }

    @Test
    void decisionAndEditBodiesPreserveCallerValues() throws Exception {
        var actions = Map.<String, Object>of("actions", List.of(Map.of("action", "update")));
        controller.applyActions(31L, actions);
        controller.stagedEdit(31L, actions);
        controller.holdOrder(31L, Map.of("reason", "inspect"));
        controller.releaseHold(31L);
        controller.ecomDecision(31L, Map.of("decision", "Rejected", "comment", "review"));
        controller.riskDecision(31L, Map.of("decision", "REVIEW", "reason", "manual"));
        var calls = List.copyOf(requests);
        assertThat(calls).extracting(Request::path).containsExactly(
                "/api/v1/orders/31/actions", "/api/v1/orders/31/staged-edit", "/api/v1/orders/31/hold",
                "/api/v1/orders/31/release-hold", "/api/v1/orders/31/ecom-decision",
                "/api/v1/orders/31/risk-decision");
        assertThat(json.readTree(calls.get(0).body())).isEqualTo(json.valueToTree(actions));
        assertThat(calls.get(1).body()).isEqualTo(calls.get(0).body());
        assertThat(json.readTree(calls.get(2).body()).get("reason").asText()).isEqualTo("inspect");
        assertThat(calls.get(3).body()).isEmpty();
        assertThat(json.readTree(calls.get(4).body()).get("comment").asText()).isEqualTo("review");
        assertThat(json.readTree(calls.get(5).body()).get("decision").asText()).isEqualTo("REVIEW");
    }

    @Test
    void directAdminCreationCannotBypassCommerceQuote() {
        fails(410, () -> controller.createOrder(Map.of("idempotencyKey", KEY, "channel", "RETAIL", "amount", 1)));
        assertThat(requests).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(audit, metrics, legacy);
    }

    @Test
    void confirmAndReadBackExactlyTheReturnedOrder() {
        response = ORDER.replace("DRAFT", "CONFIRMED");
        var receipt = controller.confirmOrder(31L).getData();
        var detail = controller.getOrder(receipt.id()).getData();
        assertThat(receipt.orderNo()).isEqualTo("ORIGINAL-31");
        assertThat(detail.orderNo()).isEqualTo(receipt.orderNo());
        assertThat(detail.status()).isEqualTo("CONFIRMED");
        assertThat(requests).extracting(Request::path).containsExactly("/api/v1/orders/31/confirm", "/api/v1/orders/31");
        org.mockito.Mockito.verify(metrics).orderConfirmed();
        org.mockito.Mockito.verify(audit).recordAction("ORDER", "31", "STATUS_CHANGE", "system",
                "SUCCESS", "UNKNOWN", "CONFIRMED");
        org.mockito.Mockito.verifyNoMoreInteractions(audit, metrics);
    }

    @Test
    void mismatchedReadbackIsRejectedBeforeLocalLookups() {
        response = ORDER.replace("31", "32");
        fails(503, () -> controller.getOrder(31L));
        org.mockito.Mockito.verifyNoInteractions(audit, metrics, legacy, payments);
    }

    @Test
    void successfulBatchPreservesLongIdsAndAuditOrder() {
        response = ORDER.replace("DRAFT", "CANCELLED");
        secondResponse = response.replace("31", "4294967297");
        var receipts = controller.batchCancelOrders(Map.of("ids", List.of(31, 4294967297L), "reason", "reason")).getData();
        assertThat(receipts).extracting(item -> item.orderNo()).containsExactly("ORIGINAL-31", "ORIGINAL-4294967297");
        assertThat(requests).extracting(Request::path).containsExactly(
                "/api/v1/orders/31/cancel", "/api/v1/orders/4294967297/cancel");
        var sequence = org.mockito.Mockito.inOrder(audit);
        for (String id : List.of("31", "4294967297")) {
            sequence.verify(audit).recordAction("ORDER", id, "STATUS_CHANGE", "system",
                    "SUCCESS", "UNKNOWN", "CANCELLED|reason");
        }
        org.mockito.Mockito.verifyNoMoreInteractions(audit);
        org.mockito.Mockito.verifyNoInteractions(legacy);
    }

    @ParameterizedTest
    @ValueSource(strings = {"wrongId", "wrongState", "rejected", "unavailable"})
    void partialBatchCannotSucceedOrAuditAnUnverifiedOrder(String error) {
        response = ORDER.replace("DRAFT", "CONFIRMED");
        secondResponse = switch (error) {
            case "wrongId" -> response;
            case "wrongState" -> ORDER.replace("31", "32");
            default -> "private upstream detail";
        };
        secondStatus = switch (error) {
            case "rejected" -> 403;
            case "unavailable" -> 500;
            default -> 200;
        };
        fails(error.equals("rejected") ? 403 : 503, () -> controller.batchConfirmOrders(List.of(31L, 32L, 33L)));
        assertThat(requests).extracting(Request::path).containsExactly("/api/v1/orders/31/confirm", "/api/v1/orders/32/confirm");
        org.mockito.Mockito.verify(audit).recordAction("ORDER", "31", "STATUS_CHANGE", "system",
                "SUCCESS", "UNKNOWN", "CONFIRMED");
        org.mockito.Mockito.verifyNoMoreInteractions(audit);
        org.mockito.Mockito.verifyNoInteractions(legacy);
    }

    @Test
    void batchCancelStopsOnConflict() {
        status = 409;
        fails(409, () -> controller.batchCancelOrders(Map.of("ids", List.of(31, 32), "reason", "reason")));
        assertThat(requests).extracting(Request::path).containsExactly("/api/v1/orders/31/cancel");
        org.mockito.Mockito.verifyNoInteractions(legacy, audit, metrics);
    }

    @Test
    void invalidTailIsRejectedBeforeExecutingAnyOrder() {
        for (Object invalid : List.of(0, -1L, 32.5, "32", new java.math.BigInteger("18446744073709551647"))) {
            fails(400, () -> controller.batchCancelOrders(Map.of("ids", List.of(31, invalid), "reason", "reason")));
        }
        fails(400, () -> controller.batchConfirmOrders(java.util.Arrays.asList(31L, null)));
        fails(400, () -> controller.batchCancelOrders(Map.of("ids", List.of(31))));
        assertThat(requests).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(legacy, audit, metrics);
    }

    @Test
    void timedOutCommandDoesNotStartNextOrderOrRecordSuccess() {
        var connector = new org.springframework.http.client.reactive.ReactorClientHttpConnector(
                reactor.netty.http.client.HttpClient.create().responseTimeout(java.time.Duration.ofMillis(250)));
        ReflectionTestUtils.setField(controller, "orderServiceClient",
                new OrderServiceClient(WebClient.builder().clientConnector(connector)));
        Object timed = ReflectionTestUtils.getField(controller, "orderServiceClient");
        ReflectionTestUtils.setField(timed, "orderServiceUrl", "http://127.0.0.1:" + server.getAddress().getPort());
        holdResponse = true;
        fails(503, () -> controller.batchConfirmOrders(List.of(31L, 32L)));
        assertThat(requests).extracting(Request::path).containsExactly("/api/v1/orders/31/confirm");
        org.mockito.Mockito.verifyNoInteractions(legacy, audit, metrics);
    }
}
