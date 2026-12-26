package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.CommerceRuntimeApplication;
import com.deepcommerce.apps.commerce.OrderReadTls;
import com.deepcommerce.proto.order.GetOrderRequest;
import com.deepcommerce.proto.order.CreateDraftRequest;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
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

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(classes = {CommerceRuntimeApplication.class, QuoteFixture.Trust.class, QuotedDraftTest.TestOrigin.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"ce.commerce.checkout.enabled=true", "ce.commerce.checkout.grpc.enabled=true", "spring.config.name=commerce-runtime",
                "spring.main.web-application-type=servlet", "ce.order-search.capture-enabled=true",
                "ce.commerce.order-read.grpc.enabled=true", "ce.commerce.order-read.grpc.port=0"})
@ActiveProfiles("commerce-api")
class GrpcQuotedDraftTest extends QuoteFixture {
    private static final OrderReadTls tls = new OrderReadTls();

    @DynamicPropertySource
    static void settingsForTls(DynamicPropertyRegistry registry) throws Exception {
        tls.configure(registry);
    }

    @Autowired Server grpc;
    @Autowired PlatformTransactionManager manager;
    @Autowired TestRestTemplate http;

    @Test void createOverTlsGrpcThenReplayTheSameCommandOverHttp() throws Exception {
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
        var command = CreateDraftRequest.newBuilder().setCartId("C").setChannel("WEB").setCustomerId("91")
                .setDraft(true).setShippingAddress("Example").build();
        var channel = tls.channel(grpc);
        try {
            var stub = tls.client(channel, owner, "Tenant-A");
            assertThatThrownBy(() -> stub.createDraft(command))
                    .isInstanceOfSatisfying(StatusRuntimeException.class,
                            e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
            var metadata = new Metadata();
            metadata.put(Metadata.Key.of("idempotency-key", Metadata.ASCII_STRING_MARSHALLER), headers.getFirst("Idempotency-Key"));
            var client = stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata));
            assertThatThrownBy(() -> client.createDraft(command.toBuilder().setCustomerId("92").build()))
                    .isInstanceOfSatisfying(StatusRuntimeException.class,
                            e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class)).isZero();
            var created = client.createDraft(command);
            var number = created.getOrderNumber();
            assertThat(number).isNotBlank().isEqualTo(created.getOrderId());
            assertThat(created.getStatus()).isEqualTo("DRAFT");
            assertThat(created.getTotalAmount()).isEqualTo("8000000000000000.23");
            assertThat(created.getCurrency()).isEqualTo("EUR");
            assertThat(client.createDraft(command)).isEqualTo(created);
            assertThatThrownBy(() -> client.createDraft(command.toBuilder().setShippingAddress("Changed").build()))
                    .isInstanceOfSatisfying(StatusRuntimeException.class,
                            e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION));
            var replay = http.postForEntity("/api/v1/orders", new HttpEntity<>("""
                    {"shippingAddress":{"detail":"Example"},"draft":true,"cartId":"C"}
                    """, headers), Map.class);
            assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            assertThat(((Map<?, ?>) replay.getBody().get("data")).get("orderNumber")).isEqualTo(number);
            var read = http.exchange("/api/v1/orders/by-order-no/" + number, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
            assertThat(read.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(((Map<?, ?>) read.getBody().get("data")).get("orderNo")).isEqualTo(number);
            assertThat(stub.getOrder(GetOrderRequest.newBuilder().setOrderId(number).build()).getOrderNumber()).isEqualTo(number);
        } finally {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Integer.class)).isOne();
    }
}
