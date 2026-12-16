package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.CommerceRuntimeApplication;
import com.deepcommerce.apps.commerce.OrderReadTls;
import com.deepcommerce.proto.order.GetOrderRequest;
import io.grpc.Server;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = {CommerceRuntimeApplication.class, QuoteFixture.Trust.class, QuotedDraftTest.TestOrigin.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"ce.commerce.checkout.enabled=true", "spring.config.name=commerce-runtime",
                "spring.main.web-application-type=servlet", "ce.order-search.capture-enabled=true",
                "ce.commerce.order-read.grpc.enabled=true", "ce.commerce.order-read.grpc.port=0"})
@ActiveProfiles("commerce-api")
class QuotedDraftTransportTest extends QuoteFixture {
    private static final OrderReadTls tls = new OrderReadTls();

    @DynamicPropertySource
    static void settingsForTls(DynamicPropertyRegistry registry) throws Exception {
        tls.configure(registry);
    }

    @Autowired Server grpc;
    @Autowired PlatformTransactionManager manager;
    @Autowired TestRestTemplate http;

    @Test void createAndReplayThenReadOriginalNumberOverHttpAndTlsGrpc() throws Exception {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            try {
                split();
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
            jdbc.update("UPDATE carts SET channel='WEB' WHERE id=12");
            capture();
        });
        String owner = token("Ren\u00e9");
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Channel", "WEB");
        headers.set("X-CE-Tenant-Id", "Tenant-A");
        headers.set("Idempotency-Key", "01940838-e40a-7111-8222-89abcdef0999");
        headers.set(HttpHeaders.AUTHORIZATION, owner);
        var body = new HttpEntity<>(QuotedDraftTest.BODY, headers);
        var first = http.postForEntity("/api/v1/orders", body, Map.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var accepted = (Map<?, ?>) first.getBody().get("data");
        String number = (String) accepted.get("orderNumber");
        assertThat(number).isNotBlank();
        assertThat(accepted.get("status")).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT order_no FROM orders", String.class)).isEqualTo(number);
        var replay = http.postForEntity("/api/v1/orders", body, Map.class);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(replay.getBody().get("data")).isEqualTo(accepted);
        var read = http.exchange("/api/v1/orders/by-order-no/" + number, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
        assertThat(read.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Map<?, ?>) read.getBody().get("data")).get("orderNo")).isEqualTo(number);
        var channel = tls.channel(grpc);
        try {
            var response = tls.client(channel, owner, "Tenant-A")
                    .getOrder(GetOrderRequest.newBuilder().setOrderId(number).build());
            assertThat(response.getOrderNumber()).isEqualTo(number);
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Integer.class)).isOne();
    }
}
