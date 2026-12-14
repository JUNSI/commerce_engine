package com.deepcommerce.e2e;

import com.deepcommerce.apps.commerce.CommerceRuntimeApplication;
import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.ownership.SellingScopeAssignments;
import com.deepcommerce.order.adapter.grpc.CheckoutGrpcMetadata;
import com.deepcommerce.order.adapter.grpc.OrderGrpcService;
import com.deepcommerce.order.adapter.web.OrderController;
import com.deepcommerce.order.infrastructure.checkout.OrderCheckoutForwarder;
import com.deepcommerce.platform.jwt.AdminActiveScope;
import com.deepcommerce.platform.outbox.OutboxCreationFacts;
import com.deepcommerce.platform.outbox.OutboxCreationFactsProvider;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.deepcommerce.proto.order.CreateDraftRequest;
import com.deepcommerce.proto.order.GetOrderRequest;
import com.deepcommerce.proto.order.ListOrdersRequest;
import com.deepcommerce.proto.order.OrderServiceGrpc;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.stub.MetadataUtils;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class OrderIntegrationTest {
    private static final String ISSUER = "https://checkout-identity.fixture.invalid";
    private static final String AUDIENCE = "checkout-service";
    private static final String OTHER_AUDIENCE = "other-checkout-service";
    private static final String SUBJECT = "checkout-web";
    private static final String KEY = "fd1ead1e-f451-48f9-8685-2441a6a22641";
    private static final String GRPC_KEY = "01890abc-1234-7000-8000-000000000018";
    private static final String PRECISION_KEY = "01890abc-1234-7000-8000-00000000001a";
    private static final String EXPIRED_KEY = "01890abc-1234-7000-8000-000000000019";
    private static final TransactionScope SCOPE = new TransactionScope(new TenantId("test-tenant"),
            new MaisonId("test-maison"), new MarketId("CN"), new SellingLegalEntityId("test-seller"));
    private static final TransactionScope OTHER_TENANT = new TransactionScope(new TenantId("other-tenant"),
            SCOPE.maisonId(), SCOPE.marketId(), SCOPE.sellingLegalEntityId());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0").withDatabaseName("order_cutover");
    @Container static final RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.12-alpine");

    @Test
    void shouldEnforceIdempotency() throws Exception {
        var signer = new RSAKeyGenerator(2048).keyID("cutover-fixture").generate();
        var controls = new CheckoutControls();
        try (var commerce = startCommerce(signer, controls); var legacy = startLegacy(port(commerce))) {
            var jdbc = commerce.getBean(JdbcTemplate.class);
            UUID quote = seedCheckout(commerce, "CUTOVER-CART", true);
            var identity = token(signer, SCOPE, "CUTOVER-CART", quote, 1);
            // Preserve the original 201/same-order-number HTTP regression on the legacy URL and body.
            String legacyBody = MAPPER.writeValueAsString(Map.of("customerId", 1, "amount", 200.00,
                    "currency", "CNY", "items", List.of()));
            assertThat(send(legacy, null, KEY, legacyBody).statusCode()).isEqualTo(401);
            assertThat(send(legacy, identity, null, legacyBody).statusCode()).isEqualTo(400);
            assertThat(send(legacy, identity, KEY, legacyBody.replace("\"customerId\":1", "\"customerId\":2")).statusCode()).isEqualTo(403);
            var foreignScope = new TransactionScope(SCOPE.tenantId(), new MaisonId("other-maison"), SCOPE.marketId(),
                    SCOPE.sellingLegalEntityId());
            assertThat(send(legacy, token(signer, foreignScope, "CUTOVER-CART", quote, 1), KEY, legacyBody)
                    .statusCode()).isEqualTo(403);
            assertThat(send(commerce, identity, KEY,
                    "{\"cartId\":\"CUTOVER-CART\",\"shippingAddress\":{},\"draft\":true}").statusCode()).isEqualTo(400);
            assertThat(orderCount(jdbc)).isZero();

            var first = send(legacy, identity, KEY, legacyBody);
            var second = send(legacy, identity, KEY, legacyBody);
            assertThat(first.statusCode()).isEqualTo(201);
            assertThat(second.statusCode()).isEqualTo(201);
            JsonNode firstOrder = MAPPER.readTree(first.body()).path("data");
            assertThat(firstOrder.path("orderNo").asText()).isNotBlank()
                    .isEqualTo(MAPPER.readTree(second.body()).path("data").path("orderNo").asText());
            assertThat(firstOrder.path("totalAmount").decimalValue()).isEqualByComparingTo("19.99");
            String orderNumber = firstOrder.path("orderNo").asText();
            var list = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port(legacy)
                    + "/api/v1/orders?customerId=1&status=DRAFT"))
                    .header("Authorization", identity).header("X-Channel", "ADMIN").GET().build();
            var denied = HTTP.send(list, HttpResponse.BodyHandlers.ofString());
            assertThat(denied.statusCode()).isEqualTo(403);
            assertThat(denied.headers().firstValue("Cache-Control")).contains("no-store");
            assertThat(MAPPER.readTree(denied.body()).required("code").asText()).isEqualTo("DC-AUTH-002");
            assertThat(denied.body()).doesNotContain(orderNumber);
            var ownDetail = read(legacy, identity, orderNumber);
            assertThat(ownDetail.statusCode()).isEqualTo(200);
            assertThat(ownDetail.headers().firstValue("Cache-Control")).contains("no-store");
            var detail = MAPPER.readTree(ownDetail.body()).path("data");
            assertThat(detail.path("id").asLong()).isEqualTo(firstOrder.path("id").asLong());
            assertThat(detail.path("orderNo").asText()).isEqualTo(orderNumber);
            assertThat(detail.path("totalAmount").decimalValue()).isEqualByComparingTo("19.99");
            assertThat(detail.path("items").get(0).path("skuId").asText()).isEqualTo("TEST-SKU");
            assertThat(read(legacy, identity, firstOrder.path("id").asText()).body()).isEqualTo(ownDetail.body());
            assertThat(read(legacy, null, orderNumber).statusCode()).isEqualTo(401);
            assertThat(read(legacy, token(signer, SCOPE, "CUTOVER-CART", quote, 2), orderNumber).statusCode()).isEqualTo(404);
            UUID foreignQuote = seedCheckout(commerce, OTHER_TENANT, "CUTOVER-CART", true);
            var foreignIdentity = token(signer, OTHER_TENANT, "CUTOVER-CART", foreignQuote, 1);
            assertThat(read(legacy, foreignIdentity, orderNumber).statusCode()).isEqualTo(404);
            assertThat(read(legacy, foreignIdentity, firstOrder.path("id").asText()).statusCode()).isEqualTo(404);

            assertThat(send(legacy, identity, KEY, legacyBody.substring(0, legacyBody.length() - 1)
                    + ",\"shippingAddress\":{\"detail\":\"different\"}}").statusCode()).isEqualTo(409);

            var grpc = NettyServerBuilder.forAddress(new InetSocketAddress("127.0.0.1", 0))
                    .addService(ServerInterceptors.intercept(new OrderGrpcService(null, null, legacy.getBean(OrderCheckoutForwarder.class)),
                            new CheckoutGrpcMetadata())).build().start();
            var channel = ManagedChannelBuilder.forAddress("127.0.0.1", grpc.getPort()).usePlaintext().build();
            try {
                var grpcRequest = CreateDraftRequest.newBuilder().setCartId("CUTOVER-CART").setChannel("WEB")
                        .setCustomerId("1").setDraft(true).build();
                var stub = OrderServiceGrpc.newBlockingStub(channel).withDeadlineAfter(8, TimeUnit.SECONDS);
                assertThatThrownBy(() -> stub.createDraft(grpcRequest)).isInstanceOfSatisfying(StatusRuntimeException.class,
                        failure -> assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED));
                var credentials = new Metadata();
                credentials.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), identity);
                credentials.put(Metadata.Key.of("idempotency-key", Metadata.ASCII_STRING_MARSHALLER), KEY);
                var verified = stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(credentials));
                var collection = ListOrdersRequest.newBuilder().setCustomerId("1").setStatus("DRAFT").build();
                assertThatThrownBy(() -> verified.listOrders(collection)).isInstanceOfSatisfying(
                        StatusRuntimeException.class, failure -> {
                            assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED);
                            assertThat(failure.getStatus().getDescription()).isEqualTo("DC-AUTH-002");
                        });
                var lookup = GetOrderRequest.newBuilder().setOrderId(orderNumber).build();
                var grpcDetail = stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(readMetadata(identity))).getOrder(lookup);
                assertThat(grpcDetail.getOrderNumber()).isEqualTo(orderNumber);
                assertThat(grpcDetail.getTotalAmount()).isEqualTo("19.99");
                assertThat(grpcDetail.getItems(0).getSkuId()).isEqualTo("TEST-SKU");
                assertThatThrownBy(() -> stub.getOrder(lookup)).isInstanceOfSatisfying(StatusRuntimeException.class,
                        failure -> assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED));
                var foreignReader = stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(readMetadata(foreignIdentity)));
                assertThatThrownBy(() -> foreignReader.getOrder(lookup)).isInstanceOfSatisfying(StatusRuntimeException.class,
                        failure -> assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND));

                long foreignId = seedOrderWithSameNumber(commerce, foreignQuote, orderNumber);
                var foreignRead = MAPPER.readTree(read(legacy, foreignIdentity, orderNumber).body()).path("data");
                assertThat(foreignRead.path("id").asLong()).isEqualTo(foreignId);
                assertThat(foreignRead.path("totalAmount").decimalValue()).isEqualByComparingTo("49.50");
                assertThat(foreignReader.getOrder(lookup).getTotalAmount()).isEqualTo("49.50");
                assertThat(read(legacy, identity, orderNumber).body()).isEqualTo(ownDetail.body());
                assertThat(read(legacy, identity, Long.toString(foreignId)).statusCode()).isEqualTo(404);

                var replay = verified.createDraft(grpcRequest);
                assertThat(replay.getOrderNumber()).isEqualTo(firstOrder.path("orderNo").asText());
                assertThat(replay.getTotalAmount()).isEqualTo("19.99");
                assertThat(verified.createDraft(grpcRequest)).isEqualTo(replay);
                assertThatThrownBy(() -> verified.createDraft(grpcRequest.toBuilder().setShippingAddress("different").build()))
                        .isInstanceOfSatisfying(StatusRuntimeException.class, failure ->
                                assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION));

                UUID grpcQuote = seedCheckout(commerce, "GRPC-CART", true);
                var grpcIdentity = token(signer, SCOPE, "GRPC-CART", grpcQuote, 1);
                var grpcCredentials = new Metadata();
                grpcCredentials.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), grpcIdentity);
                grpcCredentials.put(Metadata.Key.of("idempotency-key", Metadata.ASCII_STRING_MARSHALLER), GRPC_KEY);
                var grpcClient = stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(grpcCredentials));
                var grpcInput = grpcRequest.toBuilder().setCartId("GRPC-CART").build();
                var grpcOrder = grpcClient.createDraft(grpcInput);
                assertThat(grpcOrder.getOrderNumber()).isNotBlank().isNotEqualTo(replay.getOrderNumber());
                assertThat(grpcClient.createDraft(grpcInput)).isEqualTo(grpcOrder);
                assertThat(read(legacy, grpcIdentity, grpcOrder.getOrderNumber()).statusCode()).isEqualTo(200);
                assertThat(read(legacy, identity, grpcOrder.getOrderNumber()).statusCode()).isEqualTo(404);
                var httpReplay = send(legacy, grpcIdentity, GRPC_KEY, legacyBody);
                assertThat(httpReplay.statusCode()).isEqualTo(201);
                assertThat(MAPPER.readTree(httpReplay.body()).path("data").path("orderNo").asText())
                        .isEqualTo(grpcOrder.getOrderNumber());
            } finally {
                channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
                grpc.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
            }

            UUID preciseQuote = seedCheckout(commerce, "PRECISION-CART", true);
            var preciseIdentity = token(signer, SCOPE, "PRECISION-CART", preciseQuote, 1);
            String preciseBody = """
                    {"cartId":"PRECISION-CART","draft":true,"shippingAddress":{"latitude":12.12345678901234500011}}
                    """;
            var preciseWrite = send(legacy, preciseIdentity, PRECISION_KEY, preciseBody);
            assertThat(preciseWrite.statusCode()).isEqualTo(201);
            var directReplay = send(commerce, preciseIdentity, PRECISION_KEY, preciseBody);
            assertThat(directReplay.statusCode()).isEqualTo(201);
            assertThat(MAPPER.readTree(directReplay.body()).path("data").path("orderId").asLong())
                    .isEqualTo(MAPPER.readTree(preciseWrite.body()).path("data").path("id").asLong());
            assertThat(send(legacy, preciseIdentity, PRECISION_KEY,
                    preciseBody.replace("00011", "00012")).statusCode()).isEqualTo(409);

            UUID expired = seedCheckout(commerce, "STALE-CART", false);
            var oldPrice = token(signer, SCOPE, "STALE-CART", expired, 1);
            var needsRequote = send(legacy, oldPrice, EXPIRED_KEY, legacyBody);
            assertThat(needsRequote.statusCode()).isEqualTo(409);
            assertThat(MAPPER.readTree(needsRequote.body()).path("code").asText()).isEqualTo("DC-ORD-006");
            assertThat(jdbc.queryForObject("SELECT cart_status FROM carts WHERE cart_no='STALE-CART'", String.class))
                    .isEqualTo("InPreparation");
            assertThat(orderCount(jdbc)).isEqualTo(4);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scoped_command_receipt", Integer.class)).isEqualTo(3);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_checkout_quote", Integer.class)).isEqualTo(4);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Integer.class)).isEqualTo(3);
            try (var unavailable = startLegacy(0)) {
                assertThat(send(unavailable, identity, KEY, legacyBody).statusCode()).isEqualTo(503);
                assertThat(read(unavailable, identity, orderNumber).statusCode()).isEqualTo(503);
                assertThat(orderCount(jdbc)).isEqualTo(4);
            }
            verifyTenantRecovery(commerce, legacy, signer, controls, identity, legacyBody);
        }
    }

    private static void verifyTenantRecovery(ConfigurableApplicationContext commerce, ConfigurableApplicationContext legacy,
            RSAKey signer, CheckoutControls controls, String originalIdentity, String body) throws Exception {
        var jdbc = commerce.getBean(JdbcTemplate.class);
        String tenant = OTHER_TENANT.tenantId().value();
        UUID quote = seedCheckout(commerce, OTHER_TENANT, "RECOVERY-CART", true);
        var buyer = token(signer, OTHER_TENANT, "RECOVERY-CART", quote, 1);
        // The signed delegation remains valid while the selling assignment is withdrawn.
        controls.assigned = Set.of(SCOPE);
        controls.observedTenant = null;
        assertThat(send(legacy, buyer, KEY, body).statusCode()).isEqualTo(403);
        assertThat(controls.observedTenant).isNull();
        assertRolledBack(jdbc, tenant);

        controls.assigned = Set.of(SCOPE, OTHER_TENANT);
        controls.wrongOrigin = true;
        assertThat(send(legacy, buyer, KEY, body).statusCode()).isEqualTo(403);
        assertThat(controls.observedTenant).isEqualTo(tenant);
        assertRolledBack(jdbc, tenant);

        // Reuse tenant A's key. Only tenant B's own order can be replayed here.
        controls.wrongOrigin = false;
        var accepted = send(legacy, buyer, KEY, body);
        assertThat(accepted.statusCode()).isEqualTo(201);
        var order = MAPPER.readTree(accepted.body()).required("data");
        String number = order.required("orderNo").asText();
        assertThat(number).isNotBlank();
        var replay = send(legacy, buyer, KEY, body);
        assertThat(replay.statusCode()).isEqualTo(201);
        assertThat(MAPPER.readTree(replay.body()).required("data").required("orderNo").asText()).isEqualTo(number);
        assertThat(read(legacy, buyer, number).statusCode()).isEqualTo(200);
        assertThat(read(legacy, originalIdentity, number).statusCode()).isEqualTo(404);
        assertThat(orderCount(jdbc)).isEqualTo(5);
        long id = order.required("id").asLong();
        assertThat(jdbc.queryForObject("SELECT order_no FROM order_ownership WHERE tenant_id=? AND order_id=?",
                String.class, tenant, id)).isEqualTo(number);
        assertThat(jdbc.queryForObject("SELECT quote_id FROM order_checkout_quote WHERE tenant_id=? AND order_id=?",
                String.class, tenant, id)).isEqualTo(quote.toString());
        assertThat(jdbc.queryForObject("SELECT result_id FROM scoped_command_receipt WHERE tenant_id=?",
                Long.class, tenant)).isEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT aggregate_id FROM outbox_events WHERE tenant_id=?",
                String.class, tenant)).isEqualTo(Long.toString(id));
    }

    private static void assertRolledBack(JdbcTemplate jdbc, String tenant) {
        assertThat(orderCount(jdbc)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_ownership", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_checkout_quote", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scoped_command_receipt WHERE tenant_id=?", Integer.class, tenant)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT cart_status FROM carts WHERE cart_no='RECOVERY-CART'", String.class))
                .isEqualTo("InPreparation");
    }

    @Test
    void forwarderRejectsMalformedAndOversizedSuccessResponses() throws Exception {
        String accepted = """
                {"data":{"id":1,"orderNo":"FIXTURE-ORDER","status":"DRAFT","channel":"WEB","customerId":1,
                "totalAmount":19.99,"currency":"CNY","version":0}}
                """;
        var reply = new AtomicReference<>(accepted);
        var stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/internal/commerce/checkout/orders", request -> {
            try (request) {
                byte[] body = reply.get().getBytes(StandardCharsets.UTF_8);
                request.sendResponseHeaders(201, body.length);
                request.getResponseBody().write(body);
            }
        });
        stub.start();
        try (var legacy = startLegacy(stub.getAddress().getPort())) {
            assertThat(send(legacy, "Bearer fixture", KEY, "{}").statusCode()).isEqualTo(201);
            reply.set("{}");
            assertThat(send(legacy, "Bearer fixture", KEY, "{}").statusCode()).isEqualTo(503);
            reply.set(accepted + " ".repeat(65_536));
            assertThat(send(legacy, "Bearer fixture", KEY, "{}").statusCode()).isEqualTo(503);
            reply.set("{\"data\":{}," + accepted.strip().substring(1));
            assertThat(send(legacy, "Bearer fixture", KEY, "{}").statusCode()).isEqualTo(503);
            reply.set(accepted + "{}");
            assertThat(send(legacy, "Bearer fixture", KEY, "{}").statusCode()).isEqualTo(503);
        } finally {
            stub.stop(0);
        }
    }

    private static HttpResponse<String> read(ConfigurableApplicationContext legacy, String bearer, String reference) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port(legacy) + "/api/v1/orders/" + reference)).GET();
        if (bearer != null) request.header("Authorization", bearer);
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Metadata readMetadata(String bearer) {
        var metadata = new Metadata();
        metadata.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), bearer);
        return metadata;
    }

    private static HttpResponse<String> send(ConfigurableApplicationContext legacy, String bearer, String key, String body)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port(legacy) + "/api/v1/orders"))
                .header("Content-Type", "application/json").header("X-Channel", "WEB")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (bearer != null) request.header("Authorization", bearer);
        if (key != null) request.header("Idempotency-Key", key);
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static int port(ConfigurableApplicationContext application) {
        return ((ServletWebServerApplicationContext) application).getWebServer().getPort();
    }

    private static int orderCount(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class);
    }

    private static String token(RSAKey signer, TransactionScope scope, String cart, UUID quote, int buyer) throws Exception {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER)
                .audience(scope.tenantId().equals(OTHER_TENANT.tenantId()) ? OTHER_AUDIENCE : AUDIENCE).subject(SUBJECT)
                .jwtID(UUID.randomUUID().toString()).issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(600)))
                .claim("checkout_delegation", Map.of("scope", AdminActiveScope.encode(scope), "channel", "WEB",
                        "cartId", cart, "quoteId", quote.toString(), "buyerId", Integer.toString(buyer))).build();
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signer.getKeyID()).build(), claims);
        token.sign(new RSASSASigner(signer));
        return "Bearer " + token.serialize();
    }

    private static final class CheckoutControls {
        volatile Set<TransactionScope> assigned = Set.of(SCOPE, OTHER_TENANT);
        volatile boolean wrongOrigin;
        volatile String observedTenant;
    }

    private static ConfigurableApplicationContext startCommerce(RSAKey signer) {
        return startCommerce(signer, new CheckoutControls());
    }

    private static ConfigurableApplicationContext startCommerce(RSAKey signer, CheckoutControls controls) {
        var app = new SpringApplication(CommerceRuntimeApplication.class);
        app.addInitializers(context -> {
            context.getBeanFactory().registerSingleton("scopeFixture", (SellingScopeAssignments) () ->
                    Optional.of(new SellingScopeAssignments.Snapshot(controls.assigned)));
            context.getBeanFactory().registerSingleton("identityFixture", new CommerceIdentitySource() {
                @Override public Optional<Snapshot> activeSnapshot() {
                    var keys = new JWKSet(signer.toPublicJWK());
                    return Optional.of(new Snapshot(List.of(new Binding(SCOPE.tenantId(), Kind.SERVICE, ISSUER, AUDIENCE, keys),
                            new Binding(OTHER_TENANT.tenantId(), Kind.SERVICE, ISSUER, OTHER_AUDIENCE, keys))));
                }

                @Override public TokenStatus status(Binding binding, String authorization, String subject) {
                    return TokenStatus.ACTIVE;
                }
            });
            context.getBeanFactory().registerSingleton("factsFixture", (OutboxCreationFactsProvider) (kind, id) -> {
                var jdbc = context.getBean(JdbcTemplate.class);
                var order = jdbc.queryForMap("""
                        SELECT o.version,o.channel,s.tenant_id FROM orders o
                        JOIN order_ownership s ON s.order_id=o.id WHERE o.id=?
                        """, id);
                String tenant = (String) order.get("tenant_id");
                controls.observedTenant = tenant;
                return new OutboxCreationFacts(controls.wrongOrigin ? SCOPE.tenantId().value() : tenant, "commerce", (Long) order.get("version"),
                        "fixture-trace", "test-release", null, (String) order.get("channel"), null, null);
            });
        });
        String grant = "--ce.checkout.delegation.grants[0].";
        String otherGrant = "--ce.checkout.delegation.grants[1].";
        return app.run("--spring.config.name=commerce-runtime", "--spring.profiles.active=commerce-api",
                "--server.address=127.0.0.1", "--server.port=0",
                "--spring.datasource.url=" + mysql.getJdbcUrl(), "--spring.datasource.username=" + mysql.getUsername(),
                "--spring.datasource.password=" + mysql.getPassword(), "--spring.rabbitmq.host=" + rabbit.getHost(),
                "--spring.rabbitmq.port=" + rabbit.getAmqpPort(), "--spring.rabbitmq.username=" + rabbit.getAdminUsername(),
                "--spring.rabbitmq.password=" + rabbit.getAdminPassword(),
                "--ce.checkout.http.enabled=true", "--ce.checkout.delegation.enabled=true",
                grant + "issuer=" + ISSUER, grant + "audience=" + AUDIENCE, grant + "subject=" + SUBJECT,
                grant + "tenant=" + SCOPE.tenantId().value(), grant + "maison=" + SCOPE.maisonId().value(),
                grant + "market=" + SCOPE.marketId().value(), grant + "seller=" + SCOPE.sellingLegalEntityId().value(),
                otherGrant + "issuer=" + ISSUER, otherGrant + "audience=" + OTHER_AUDIENCE, otherGrant + "subject=" + SUBJECT,
                otherGrant + "tenant=" + OTHER_TENANT.tenantId().value(), otherGrant + "maison=" + OTHER_TENANT.maisonId().value(),
                otherGrant + "market=" + OTHER_TENANT.marketId().value(), otherGrant + "seller=" + OTHER_TENANT.sellingLegalEntityId().value());
    }

    private static ConfigurableApplicationContext startLegacy(int commercePort) {
        return new SpringApplication(LegacyIngress.class).run("--spring.config.name=legacy-cutover-fixture",
                "--server.address=127.0.0.1", "--server.port=0", "--spring.profiles.active=test",
                "--ce.order.checkout-cutover.enabled=true",
                "--ce.order.checkout-cutover.commerce-origin=" + (commercePort > 0 ? "http://127.0.0.1:" + commercePort : ""));
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class, JacksonAutoConfiguration.class, HttpMessageConvertersAutoConfiguration.class})
    static class LegacyIngress {
        @Bean OrderCheckoutForwarder orderCheckoutForwarder(Environment env, ObjectMapper mapper) {
            return new OrderCheckoutForwarder(env, mapper);
        }

        @Bean OrderController orderController(OrderCheckoutForwarder forwarder, ObjectMapper mapper) {
            // Only transports run here; both old writers are deliberately absent.
            return new OrderController(null, forwarder, mapper);
        }
    }

    private static UUID seedCheckout(ConfigurableApplicationContext commerce, String number, boolean active) {
        return seedCheckout(commerce, SCOPE, number, active);
    }

    private static UUID seedCheckout(ConfigurableApplicationContext commerce, TransactionScope scope, String number, boolean active) {
        var jdbc = commerce.getBean(JdbcTemplate.class);
        return new TransactionTemplate(commerce.getBean(PlatformTransactionManager.class)).execute(status -> {
            String master = number + "-MASTER";
            long rootId = cart(jdbc, scope, master, null);
            long checkoutId = cart(jdbc, scope, number, master);
            long rootLine = line(jdbc, rootId, "root-line", "CheckedOut");
            long childLine = line(jdbc, checkoutId, "child-line", "Open");
            jdbc.update("""
                    INSERT INTO checkout_cart_lineage (checkout_line_id,checkout_cart_id,master_line_id,master_cart_id,
                        tenant_id,maison_id,market_id,selling_legal_entity_id,quantity)
                    VALUES (?,?,?,?,?,?,?,?,1)
                    """, childLine, checkoutId, rootLine, rootId, scope.tenantId().value(), scope.maisonId().value(),
                    scope.marketId().value(), scope.sellingLegalEntityId().value());
            var quote = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO checkout_quote_snapshot (quote_id,cart_id,tenant_id,maison_id,market_id,
                        selling_legal_entity_id,cart_version,currency,price_source,price_version,rounding_mode,
                        created_at,expires_at,total_amount,breakdown)
                    VALUES (?,?,?,?,?,?,0,'CNY','test-price','fixture-v1','HALF_EVEN',
                        TIMESTAMPADD(SECOND,-60,UTC_TIMESTAMP(6)),TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6)),19.99,?)
                    """, quote.toString(), checkoutId, scope.tenantId().value(), scope.maisonId().value(),
                    scope.marketId().value(), scope.sellingLegalEntityId().value(), active ? 600 : -30, """
                    {"lines":[{"cartLineId":%d,"cartLineVersion":0,"sku":"TEST-SKU","quantity":1,"unitPrice":19.99,"adjustments":[]}],"adjustments":[]}
                    """.formatted(childLine));
            return quote;
        });
    }

    private static long cart(JdbcTemplate jdbc, TransactionScope scope, String number, String master) {
        jdbc.update("""
                INSERT INTO carts (cart_no,type,master_cart_id,cart_status,channel,currency,customer_id)
                VALUES (?,?,?,'InPreparation','WEB','CNY','1')
                """, number, master == null ? "OnlineSales" : "Checkout", master);
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("""
                INSERT INTO cart_ownership (cart_id,cart_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                VALUES (?,?,?,?,?,?,0)
                """, id, number, scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value());
        return id;
    }

    private static long seedOrderWithSameNumber(ConfigurableApplicationContext commerce, UUID quote, String orderNo) {
        var jdbc = commerce.getBean(JdbcTemplate.class);
        return new TransactionTemplate(commerce.getBean(PlatformTransactionManager.class)).execute(status -> {
            jdbc.update("""
                    INSERT INTO orders (order_no,channel,customer_id,status,total_amount,currency)
                    VALUES (?,'WEB',1,'CONFIRMED',49.50,'CNY')
                    """, orderNo);
            long orderId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            jdbc.update("""
                    INSERT INTO order_ownership (order_id,order_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                    SELECT ?,?,tenant_id,maison_id,market_id,selling_legal_entity_id,0
                    FROM checkout_quote_snapshot WHERE quote_id=?
                    """, orderId, orderNo, quote.toString());
            jdbc.update("""
                    INSERT INTO order_checkout_quote (order_id,cart_id,quote_id,tenant_id,maison_id,market_id,selling_legal_entity_id)
                    SELECT ?,cart_id,quote_id,tenant_id,maison_id,market_id,selling_legal_entity_id
                    FROM checkout_quote_snapshot WHERE quote_id=?
                    """, orderId, quote.toString());
            return orderId;
        });
    }

    private static long line(JdbcTemplate jdbc, long cart, String number, String state) {
        jdbc.update("INSERT INTO cart_items (cart_id,line_id,sku_id,qty,line_status) VALUES (?,?,'TEST-SKU',1,?)",
                cart, number, state);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
