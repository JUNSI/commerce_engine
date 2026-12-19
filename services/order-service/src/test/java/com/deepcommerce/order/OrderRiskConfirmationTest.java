package com.deepcommerce.order;

import com.deepcommerce.detection.v1.Detection.RiskCheckRequest;
import com.deepcommerce.detection.v1.Detection.RiskCheckResponse;
import com.deepcommerce.detection.v1.RiskServiceGrpc;
import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.proto.order.ConfirmRequest;
import com.deepcommerce.proto.order.OrderServiceGrpc;
import io.grpc.*;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class OrderRiskConfirmationTest extends AbstractIntegrationTest {
    @Container
    static final GenericContainer<?> search = OrderSearchTestInfrastructure.elasticsearch;
    static Server risk;
    static final AtomicInteger calls = new AtomicInteger();
    static volatile String decision;

    @DynamicPropertySource
    static void endpoints(DynamicPropertyRegistry registry) throws Exception {
        OrderSearchTestInfrastructure.search(registry);
        risk = io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
                .forAddress(new InetSocketAddress("127.0.0.1", 0))
                .addService(new RiskServiceGrpc.RiskServiceImplBase() {
                    @Override
                    public void riskCheck(RiskCheckRequest request, StreamObserver<RiskCheckResponse> observer) {
                        calls.incrementAndGet();
                        if ("OUTAGE".equals(decision)) {
                            observer.onError(Status.UNAVAILABLE.asRuntimeException());
                            return;
                        }
                        observer.onNext(RiskCheckResponse.newBuilder().setDecision(decision)
                                .addReasons("private-risk-detail").build());
                        observer.onCompleted();
                    }
                }).build().start();
        registry.add("grpc.client.detection-service.address", () -> "static://127.0.0.1:" + risk.getPort());
        registry.add("grpc.client.detection-service.negotiation-type", () -> "plaintext");
        registry.add("grpc.server.address", () -> "127.0.0.1");
    }

    @AfterAll static void stop() throws Exception {
        if (risk != null) risk.shutdownNow().awaitTermination(10, TimeUnit.SECONDS);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired TestRestTemplate http;
    private String number;
    private long id;

    private void draft(String result) {
        calls.set(0);
        decision = result;
        number = UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO orders(order_no,status,channel,customer_id,total_amount,currency,draft_order)"
                + " VALUES (?,'DRAFT','WEB',1,42,'EUR',1)", number);
        id = jdbc.queryForObject("SELECT id FROM orders WHERE order_no=?", Long.class, number);
    }

    private ResponseEntity<Map> confirm() {
        // Apache HttpClient may transparently retry 503 responses, including POST.
        // Send precisely one transport request for each asserted risk evaluation.
        http.getRestTemplate().setRequestFactory(new org.springframework.http.client.JdkClientHttpRequestFactory());
        var headers = new HttpHeaders();
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        headers.set("X-Channel", "WEB");
        return http.postForEntity("/api/v1/orders/{id}/confirm", new HttpEntity<>(headers), Map.class, id);
    }

    private void stored(String expectedState, String expectedDecision, String... events) {
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?", String.class, id)).isEqualTo(expectedState);
        assertThat(jdbc.queryForObject("SELECT risk_decision FROM orders WHERE id=?", String.class, id)).isEqualTo(expectedDecision);
        assertThat(jdbc.queryForList("SELECT event_type FROM outbox_events WHERE aggregate_id=?", String.class, number))
                .containsExactly(events);
    }

    @Test void rejectCommitsCancellationAndNeverRepeatsIt() {
        draft("REJECT");
        for (int i = 0; i < 2; i++) {
            var response = confirm();
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(response.getBody()).containsEntry("code", "DC-DET-001");
            assertThat(response.getBody().toString()).doesNotContain("private-risk-detail");
            stored("CANCELLED", "REJECT", "order.cancelled.v1");
            decision = "PASS";
        }
        assertThat(calls.get()).isOne();
    }

    @Test void reviewDoesNotConfirmOnAnotherSubmission() {
        draft("REVIEW");
        for (int i = 0; i < 2; i++) {
            var response = confirm();
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(response.getBody()).containsEntry("code", "DC-DET-002");
            stored("DRAFT", "REVIEW", "order.risk.review.v1");
            decision = "PASS";
        }
        assertThat(calls.get()).isOne();
    }

    @ParameterizedTest @ValueSource(strings = {"OUTAGE", "", "UNKNOWN", "pass"})
    void unavailableOrInvalidDecisionCannotConfirm(String result) {
        draft(result);
        assertThat(confirm().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        stored("DRAFT", null);
        assertThat(calls.get()).isOne();
    }

    @Test void onlyExplicitPassConfirms() {
        draft("PASS");
        assertThat(confirm().getStatusCode()).isEqualTo(HttpStatus.OK);
        stored("CONFIRMED", "PASS", "order.confirmed.v1");
    }

    @Test void outboxFailureRollsBackCancellation() {
        draft("REJECT");
        // Only this generated aggregate is rejected. No trigger or privileged MySQL settings required.
        jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT reject_event CHECK (aggregate_id <> '" + number + "')");
        try {
            assertThat(confirm().getStatusCode().is5xxServerError()).isTrue();
            assertThat(calls.get()).isOne();
            stored("DRAFT", null);
        } finally {
            jdbc.execute("ALTER TABLE outbox_events DROP CHECK reject_event");
        }
    }

    @Test void grpcCannotAcknowledgeMissingOrRejectedOrders() throws Exception {
        draft("REJECT");
        var channel = ManagedChannelBuilder.forTarget("dns:///127.0.0.1:19081").usePlaintext().build();
        try {
            var client = OrderServiceGrpc.newBlockingStub(channel).withDeadlineAfter(15, TimeUnit.SECONDS);
            assertThatExceptionOfType(StatusRuntimeException.class).isThrownBy(() ->
                    client.confirm(ConfirmRequest.newBuilder().setOrderId("missing").build()))
                    .satisfies(e -> assertThat(e.getStatus().getCode()).as(e.getStatus().toString()).isEqualTo(Status.Code.NOT_FOUND));
            assertThatExceptionOfType(StatusRuntimeException.class).isThrownBy(() ->
                    client.confirm(ConfirmRequest.newBuilder().setOrderId(number).build()))
                    .satisfies(e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION));
            stored("CANCELLED", "REJECT", "order.cancelled.v1");
        } finally {
            channel.shutdownNow().awaitTermination(10, TimeUnit.SECONDS);
        }
    }
}
