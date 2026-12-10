package com.deepcommerce.order;

import com.deepcommerce.detection.v1.Detection;
import com.deepcommerce.detection.v1.RiskServiceGrpc;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class OrderRiskConfirmationIntegrationTest extends LegacyOrderRuntimeFixture {
    private static final Map<String, String> DECISIONS = new ConcurrentHashMap<>();
    private static Server riskServer;

    @Autowired private TestRestTemplate http;
    @Autowired private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void riskAddress(DynamicPropertyRegistry registry) {
        try {
            riskServer = ServerBuilder.forPort(0).addService(new RiskServiceGrpc.RiskServiceImplBase() {
                @Override
                public void riskCheck(Detection.RiskCheckRequest request, StreamObserver<Detection.RiskCheckResponse> result) {
                    var decision = DECISIONS.get(request.getOrderId());
                    if (decision == null || "RPC_ERROR".equals(decision)) {
                        result.onError(Status.UNAVAILABLE.asRuntimeException());
                        return;
                    }
                    result.onNext(Detection.RiskCheckResponse.newBuilder().setDecision(decision).build());
                    result.onCompleted();
                }
            }).build().start();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        registry.add("grpc.client.detection-service.address", () -> "static://127.0.0.1:" + riskServer.getPort());
        registry.add("grpc.client.detection-service.negotiation-type", () -> "PLAINTEXT");
    }

    @AfterAll
    static void stopRiskServer() throws InterruptedException {
        if (riskServer != null) {
            riskServer.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @ParameterizedTest
    @CsvSource({
            "PASS, 200, CONFIRMED, PASS, order.confirmed.v1",
            "REJECT, 422, CANCELLED, REJECT, order.cancelled.v1",
            "REVIEW, 422, DRAFT, REVIEW, NONE",
            "RPC_ERROR, 503, DRAFT, NONE, NONE",
            "UNRECOGNIZED, 503, DRAFT, NONE, NONE"
    })
    void confirmationReportsActualRiskOutcomeAndPersistsOnlyKnownDecisions(
            String answer, int expectedHttp, String expectedStatus, String expectedRisk, String expectedEvent) {
        var body = createDraft();
        String number = (String) body.get("orderNo");
        DECISIONS.put(number, answer);
        try {
            var confirmation = http.postForEntity("/api/v1/orders/{id}/confirm", null, Map.class, body.get("id"));
            assertThat(confirmation.getStatusCode().value()).isEqualTo(expectedHttp);
            var row = jdbc.queryForMap("SELECT status, risk_decision, draft_order FROM orders WHERE order_no=?", number);
            assertThat(row).containsEntry("status", expectedStatus).containsEntry("risk_decision",
                    "NONE".equals(expectedRisk) ? null : expectedRisk);
            if ("DRAFT".equals(expectedStatus)) {
                assertThat(row.get("draft_order")).isEqualTo(body.get("draftOrder"));
            }
            if ("REJECT".equals(answer)) {
                assertThat(confirmation.getBody()).containsEntry("code", "DC-DET-001");
                DECISIONS.remove(number);
                var replay = http.postForEntity("/api/v1/orders/{id}/confirm", null, Map.class, body.get("id"));
                assertThat(replay.getStatusCode().value()).isEqualTo(422);
            } else if ("REVIEW".equals(answer)) {
                assertThat(confirmation.getBody()).containsEntry("code", "DC-DET-002");
            } else if (expectedHttp == 503) {
                assertThat(confirmation.getBody()).containsEntry("code", "DC-ADP-001");
            }
            var events = jdbc.queryForList("""
                    SELECT event_type FROM outbox_events WHERE aggregate_id=?
                    AND event_type IN ('order.confirmed.v1','order.cancelled.v1')
                    """, String.class, number);
            assertThat(events).containsExactlyElementsOf("NONE".equals(expectedEvent) ? List.of() : List.of(expectedEvent));
        } finally {
            DECISIONS.remove(number);
        }
    }
    @Test
    void rejectedOutcomeIsNotReportedIfCancellationCannotCommit() {
        var draft = createDraft();
        String number = (String) draft.get("orderNo");
        assertThat(number).matches("[A-Za-z0-9-]+");
        DECISIONS.put(number, "REJECT");
        // This disposable fixture forces the same transaction's cancellation event to fail.
        jdbc.execute("""
                ALTER TABLE outbox_events ADD CONSTRAINT chk_test_no_failed_cancel
                CHECK (event_type <> 'order.cancelled.v1' OR aggregate_id <> '%s')
                """.formatted(number));
        try {
            var response = http.postForEntity("/api/v1/orders/{id}/confirm", null, Map.class, draft.get("id"));
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
            assertThat(jdbc.queryForMap("SELECT status, risk_decision FROM orders WHERE order_no=?", number))
                    .containsEntry("status", "DRAFT").containsEntry("risk_decision", null);
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM outbox_events WHERE aggregate_id=? AND event_type='order.cancelled.v1'
                    """, Long.class, number)).isZero();
        } finally {
            jdbc.execute("ALTER TABLE outbox_events DROP CHECK chk_test_no_failed_cancel");
            DECISIONS.remove(number);
        }
    }

    private Map<?, ?> createDraft() {
        var headers = new HttpHeaders();
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        headers.set("X-Channel", "WEB");
        var created = http.postForEntity("/api/v1/orders",
                new HttpEntity<>(Map.of("customerId", 1, "amount", 21.50, "currency", "CNY", "items", List.of()), headers),
                Map.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var body = (Map<?, ?>) created.getBody().get("data");
        return body;
    }

}
