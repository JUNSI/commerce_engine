package com.deepcommerce.e2e;

import com.deepcommerce.apps.commerce.CommerceRuntimeApplication;
import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.management.ManagementRuntimeApplication;
import com.deepcommerce.apps.payment.PaymentRuntimeApplication;
import com.deepcommerce.common.web.dto.OrderReadViews;
import com.deepcommerce.common.web.dto.OrderPaymentViews;
import com.deepcommerce.platform.jwt.AdminActiveScope;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class AdminOrderReadIntegrationTest {
    private static final String ISSUER = "https://management-orders.fixture.invalid";
    private static final String ADMIN = "/admin/api/v1/orders";
    private static final String FROZEN = "/api/v1/admin/orders";
    private static final String DRAFTS = "/internal/management/configuration-drafts";
    private static final String ORDER_ASSIGNMENTS = "--ce.management.operator-assignments.order-read";
    private static final String DRAFT_ASSIGNMENTS = "--ce.management.operator-assignments.drafts";
    private static final String CREDENTIALS = "--ce.management.commerce-credentials.order-read";
    private static final String PAYMENT_ASSIGNMENTS = "--ce.management.operator-assignments.order-payment";
    private static final String PAYMENT_CREDENTIALS = "--ce.management.payment-credentials.order-read";
    private static final String PAYMENT_INBOUND = "--ce.payment.internal-read";
    private static final String PAYMENT_AUDIENCE = "payment-order-read";
    private static final String PAYMENT_SUBJECT = "management-payment-orders";
    private static final String LOGISTICS = "--ce.order-logistics.ingress";
    private static final String SHARED_NUMBER = "fixture-order+A";
    private static final TransactionScope A = scope("tenant-a", "maison-a", "cn", "seller-a");
    private static final TransactionScope B = scope("tenant-b", "maison-a", "cn", "seller-a");
    private static final TransactionScope OTHER_MAISON = scope("tenant-a", "maison-b", "cn", "seller-a");
    private static final TransactionScope OTHER_MARKET = scope("tenant-a", "maison-a", "hk", "seller-a");
    private static final TransactionScope OTHER_SELLER = scope("tenant-a", "maison-a", "cn", "seller-b");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Container static final MySQLContainer<?> commerceDb = new MySQLContainer<>("mysql:8.0").withDatabaseName("admin_order_commerce");
    @Container static final MySQLContainer<?> managementDb = new MySQLContainer<>("mysql:8.0").withDatabaseName("admin_order_management");
    @Container static final MySQLContainer<?> paymentDb = new MySQLContainer<>("mysql:8.0").withDatabaseName("admin_order_payment");
    @Container static final RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:3.12-alpine");

    @Test
    void ordersAreFilteredInsideCommerceBeforeManagementPaginationAndDetail(@TempDir Path credentials) throws Exception {
        var key = new RSAKeyGenerator(2048).keyID("order-read-fixture").generate();
        String forA = serviceToken(key, "orders-a");
        String forB = serviceToken(key, "orders-b");
        Path tokenA = Files.writeString(credentials.resolve("tenant-a.jwt"), forA.substring("Bearer ".length()));
        Path tokenB = Files.writeString(credentials.resolve("tenant-b.jwt"), forB.substring("Bearer ".length()));
        Path publicKeys = Files.writeString(credentials.resolve("payment-public.jwks"), new JWKSet(key.toPublicJWK()).toString());
        Path paymentA = Files.writeString(credentials.resolve("payment-a.jwt"), paymentToken(key, A));
        Path paymentB = Files.writeString(credentials.resolve("payment-b.jwt"), paymentToken(key, B));
        var delegations = new AtomicInteger();
        var paymentReads = new AtomicInteger();
        var verifier = startAdminVerifier(paymentReads);
        try (var commerce = startCommerce(key, delegations); var payment = startPayment(publicKeys, verifier)) {
            seedOrders(commerce.getBean(JdbcTemplate.class));
            seedSagas(commerce.getBean(JdbcTemplate.class));
            seedPayments(payment.getBean(JdbcTemplate.class));
            var ownerSnapshot = successfulBody(getBearer(payment, OrderPaymentViews.INTERNAL_PATH
                    + "/11?tenant=tenant-a&maison=maison-a&market=cn&seller=seller-a&orderNumber=fixture-order%2BA",
                    "Bearer " + Files.readString(paymentA)));
            assertThat(ownerSnapshot.path("payments")).extracting(row -> row.path("id").asLong()).containsExactly(101L);
            assertThat(ownerSnapshot.path("refunds")).extracting(row -> row.path("id").asLong()).containsExactly(201L);
            var application = new SpringApplication(ManagementRuntimeApplication.class);
            var managementSettings = new ArrayList<>(List.of(
                    "--spring.config.name=management-runtime", "--spring.profiles.active=test",
                    "--ce.admin-order-read.enabled=true", "--ce.admin-order-read.commerce-origin=" + origin(commerce),
                    "--ce.admin-order-payment.enabled=true", "--ce.admin-order-payment.payment-origin=" + origin(payment),
                    PAYMENT_ASSIGNMENTS + ".enabled=true", PAYMENT_CREDENTIALS + ".enabled=true",
                    "--ce.configuration-drafts.http.enabled=true", ORDER_ASSIGNMENTS + ".enabled=true",
                    DRAFT_ASSIGNMENTS + ".enabled=true", CREDENTIALS + ".enabled=true",
                    DRAFT_ASSIGNMENTS + ".grants[0].subject=draft-author",
                    DRAFT_ASSIGNMENTS + ".grants[0].tenant=" + A.tenantId().value(),
                    DRAFT_ASSIGNMENTS + ".grants[0].maison=" + A.maisonId().value(),
                    "--ce.identity.admin-verifier-url=http://127.0.0.1:" + verifier.getAddress().getPort() + "/verify"));
            managementSettings.addAll(operatorGrant(ORDER_ASSIGNMENTS, 0, A, "operator-a"));
            managementSettings.addAll(operatorGrant(ORDER_ASSIGNMENTS, 1, A, "store-operator"));
            managementSettings.addAll(operatorGrant(ORDER_ASSIGNMENTS, 2, A, "no-permission"));
            managementSettings.addAll(operatorGrant(ORDER_ASSIGNMENTS, 3, B, "operator-b"));
            managementSettings.addAll(operatorGrant(ORDER_ASSIGNMENTS, 4, A, "no-payment-role"));
            managementSettings.addAll(operatorGrant(PAYMENT_ASSIGNMENTS, 0, A, "operator-a"));
            managementSettings.addAll(operatorGrant(PAYMENT_ASSIGNMENTS, 1, B, "operator-b"));
            managementSettings.addAll(operatorGrant(PAYMENT_ASSIGNMENTS, 2, A, "no-payment-role"));
            managementSettings.addAll(credentialBinding(CREDENTIALS, 0, A, tokenA));
            managementSettings.addAll(credentialBinding(CREDENTIALS, 1, B, tokenB));
            managementSettings.addAll(credentialBinding(PAYMENT_CREDENTIALS, 0, A, paymentA));
            managementSettings.addAll(credentialBinding(PAYMENT_CREDENTIALS, 1, B, paymentB));
            try (var management = (ServletWebServerApplicationContext) application.run(
                    arguments(managementDb, managementSettings.toArray(String[]::new)))) {
                var page = successful(get(management, ADMIN + "?size=1&tenant=tenant-b&channels=RETAIL", "operator-a"));
                assertThat(page.path("total").asLong()).isEqualTo(3);
                assertThat(page.path("hasNext").asBoolean()).isTrue();
                assertThat(page.path("data").get(0).path("id").asLong()).isEqualTo(10);
                var last = successful(get(management, ADMIN + "?size=1&page=2", "operator-a"));
                assertThat(last.path("data").get(0).path("id").asLong()).isEqualTo(11);
                assertThat(last.path("hasNext").asBoolean()).isFalse();
                var exact = successfulBody(get(management, FROZEN + "?orderNumber=fixture-order%2BA&search=order%2BA"
                        + "&customerId=101&startDate=2026-02-02&endDate=2026-02-02&status=CONFIRMED", "operator-a"));
                assertThat(exact.path("totalElements").asLong()).isOne();
                assertThat(exact.path("totalPages").asLong()).isOne();
                assertThat(exact.path("size").asInt()).isEqualTo(20);
                assertThat(exact.path("data").get(0).path("orderNo").asText()).isEqualTo(SHARED_NUMBER);
                assertThat(successful(get(management, ADMIN, "operator-a")).path("size").asInt()).isEqualTo(10);
                var asc = successfulBody(get(management, FROZEN + "?size=200&sort=createdAt,asc", "operator-a"));
                assertThat(asc.path("size").asInt()).isEqualTo(200);
                assertThat(asc.path("data")).extracting(row -> row.path("id").asLong()).containsExactly(11L, 12L, 10L);
                var desc = successfulBody(get(management, FROZEN + "?sort=createdAt,desc", "operator-a"));
                assertThat(desc.path("data")).extracting(row -> row.path("id").asLong()).containsExactly(10L, 12L, 11L);
                var sameNumber = successfulBody(get(management, FROZEN + "?orderNumber=fixture-order%2BA", "operator-b"));
                assertThat(sameNumber.path("totalElements").asLong()).isOne();
                assertThat(sameNumber.path("data").get(0).path("id").asLong()).isEqualTo(21);

                var detail = successful(get(management, ADMIN + "/11", "operator-a"));
                assertThat(detail.path("customerId").asLong()).isEqualTo(101);
                assertThat(detail.path("items").get(0).path("sku").asText()).isEqualTo("fixture-own-item");
                assertThat(detail.path("history").get(0).path("reason").asText()).isEqualTo("fixture-own-history");
                assertThat(detail.has("scope")).isFalse();
                assertThat(detail.path("saga").path("status").asText()).isEqualTo("AVAILABLE");
                var workflows = detail.path("saga").path("workflows");
                assertThat(workflows).extracting(row -> row.path("id").asLong()).containsExactly(301L);
                assertThat(workflows.get(0).required("dryRun").asBoolean(true)).isFalse();
                assertThat(workflows.get(0).path("steps")).extracting(row -> row.path("name").asText())
                        .containsExactly("check-stock", "await-payment");
                assertThat(workflows.toString()).doesNotContain("private-fixture", "saga_key", "error_message");
                var paymentSection = detail.required("payment");
                assertThat(paymentSection.path("status").asText()).isEqualTo("AVAILABLE");
                assertThat(paymentSection.path("payments")).extracting(row -> row.path("id").asLong()).containsExactly(101L);
                assertThat(paymentSection.path("refunds")).extracting(row -> row.path("id").asLong()).containsExactly(201L);
                assertThat(paymentSection.path("payments").get(0).path("paidAt").asText()).startsWith("2026-02-02T12:30");
                assertThat(paymentSection.toString()).doesNotContain("fixture-private-psp", "scope");
                var detailB = successful(get(management, FROZEN + "/21", "operator-b"));
                assertThat(detailB.path("saga").path("workflows")).extracting(row -> row.path("id").asLong()).containsExactly(302L);
                assertThat(detailB.path("saga").path("workflows").get(0).required("dryRun").asBoolean()).isTrue();
                var tenantB = detailB.required("payment");
                assertThat(tenantB.path("payments")).extracting(row -> row.path("id").asLong()).containsExactly(102L);
                assertThat(tenantB.path("refunds")).extracting(row -> row.path("id").asLong()).containsExactly(202L);
                var emptyOrder = successful(get(management, FROZEN + "/10", "operator-a"));
                assertThat(emptyOrder.path("saga").path("status").asText()).isEqualTo("AVAILABLE");
                assertThat(emptyOrder.path("saga").required("workflows").size()).isZero();
                var empty = emptyOrder.required("payment");
                assertThat(empty.path("status").asText()).isEqualTo("AVAILABLE");
                assertThat(empty.required("payments").size()).isZero();
                var paymentJdbc = payment.getBean(JdbcTemplate.class);
                for (int offset = 0; offset <= OrderPaymentViews.MAX_ROWS; offset++) {
                    seedPayment(paymentJdbc, 1000L + offset, "bulk-payment-" + offset, 10L, "fixture-own-newer", A);
                }
                var bounded = successful(get(management, FROZEN + "/10", "operator-a")).required("payment");
                assertThat(bounded.path("status").asText()).isEqualTo("UNAVAILABLE");
                assertThat(bounded.has("payments")).isFalse();
                var tooManySteps = successful(get(management, FROZEN + "/12", "operator-a"));
                assertThat(tooManySteps.path("id").asLong()).isEqualTo(12L);
                assertThat(tooManySteps.path("saga").path("status").asText()).isEqualTo("UNAVAILABLE");
                assertThat(tooManySteps.path("saga").has("workflows")).isFalse();
                assertSagaLookupFailureKeepsOrder(management, commerce.getBean(JdbcTemplate.class));
                verifyLogistics(management, commerce, forA, serviceToken(key, "logistics-a", "integration-logistics"),
                        serviceToken(key, "logistics-b", "integration-logistics"));
                int beforePaymentDenials = paymentReads.get();
                assertThat(getBearer(payment, "/internal/payment/payments?tenant=tenant-a&maison=maison-a&market=cn&seller=seller-a",
                        "Bearer " + Files.readString(paymentA)).statusCode()).isEqualTo(403);
                for (long id : List.of(13L, 14L, 15L, 16L, 21L, 22L, 23L, 24L, 99L)) {
                    assertThat(get(management, FROZEN + "/" + id, "operator-a").statusCode()).isEqualTo(404);
                }
                assertThat(get(management, ADMIN + "/11", "operator-b").statusCode()).isEqualTo(404);
                var storePage = successful(get(management, ADMIN + "?stores=fixture-Store-a", "store-operator"));
                assertThat(storePage.path("total").asLong()).isOne();
                assertThat(storePage.path("data").get(0).path("id").asLong()).isEqualTo(11);
                assertThat(successful(get(management, ADMIN + "/11", "store-operator")).has("payment")).isFalse();
                assertThat(successful(get(management, ADMIN + "/11", "no-payment-role")).has("payment")).isFalse();
                assertThat(get(management, ADMIN + "/12", "store-operator").statusCode()).isEqualTo(404);
                assertThat(paymentReads.get()).isEqualTo(beforePaymentDenials);

                int before = delegations.get();
                for (String denied : List.of("unassigned", "group", "no-scope", "no-channel", "no-permission")) {
                    assertThat(get(management, ADMIN, denied).statusCode()).isEqualTo(403);
                }
                assertThat(get(management, ADMIN, "unknown").statusCode()).isEqualTo(401);
                assertThat(get(management, ADMIN, "draft-author").statusCode()).isEqualTo(403);
                assertThat(get(management, DRAFTS, "group").statusCode()).isEqualTo(403);
                assertThat(successful(get(management, DRAFTS, "draft-author")).path("total").asLong()).isZero();
                for (String path : List.of(ADMIN, ADMIN + "/11", FROZEN, FROZEN + "/11")) {
                    assertThat(getBearer(management, path, "Bearer operator-a", null).statusCode()).isEqualTo(400);
                    assertThat(getBearer(management, path, "Bearer operator-a", "WEB").statusCode()).isEqualTo(400);
                }
                assertThat(get(management, ADMIN + "?size=201", "operator-a").statusCode()).isEqualTo(400);
                assertThat(get(management, FROZEN + "?sort=id,desc", "operator-a").statusCode()).isEqualTo(400);
                assertThat(delegations.get()).isEqualTo(before);

                Files.delete(tokenA);
                assertThat(get(management, ADMIN, "operator-a").statusCode()).isEqualTo(503);
                assertThat(delegations.get()).isEqualTo(before);
                assertThat(get(management, ADMIN, "operator-b").statusCode()).isEqualTo(200);
                Files.writeString(tokenA, forB.substring("Bearer ".length()));
                assertThat(get(management, ADMIN, "operator-a").statusCode()).isEqualTo(503);
                String rotated = serviceToken(key, "orders-a");
                Files.writeString(tokenA, rotated.substring("Bearer ".length()));
                assertThat(get(management, ADMIN, "operator-a").statusCode()).isEqualTo(200);

                var privateUri = OrderReadViews.INTERNAL_PATH + "/11?tenant=tenant-a&maison=maison-a&market=cn&seller=seller-a&channels=WEB";
                assertThat(getBearer(commerce, privateUri, forB).statusCode()).isEqualTo(401);
                assertThat(getBearer(commerce, privateUri.replace("maison=maison-a", "maison=maison-b"), forA).statusCode())
                        .isEqualTo(403);
                assertThat(getBearer(commerce, privateUri.replace("&channels=WEB", ""), forA).statusCode()).isEqualTo(403);
                assertThat(get(management, ADMIN + "/11/actions", "operator-a").statusCode()).isEqualTo(404);
                payment.close();
                var degraded = successful(get(management, FROZEN + "/11", "operator-a"));
                assertThat(degraded.path("orderNo").asText()).isEqualTo(SHARED_NUMBER);
                assertThat(degraded.path("payment").path("status").asText()).isEqualTo("UNAVAILABLE");
                assertThat(degraded.path("payment").has("payments")).isFalse();
                commerce.close();
                assertThat(get(management, ADMIN, "operator-a").statusCode()).isEqualTo(503);
            }
        } finally {
            verifier.stop(0);
        }
    }

    private static void seedOrders(JdbcTemplate jdbc) {
        seed(jdbc, 10, "fixture-own-newer", A, "WEB", false);
        seed(jdbc, 11, SHARED_NUMBER, A, "WEB", false);
        seed(jdbc, 12, "fixture-own-second", A, "WEB", false);
        seed(jdbc, 13, "fixture-other-channel", A, "RETAIL", false);
        seed(jdbc, 14, "fixture-case-channel", A, "web", false);
        seed(jdbc, 15, "fixture-deleted", A, "WEB", true);
        seed(jdbc, 16, "fixture-unclaimed", null, "WEB", false);
        seed(jdbc, 21, SHARED_NUMBER, B, "WEB", false);
        seed(jdbc, 22, "fixture-other-maison", OTHER_MAISON, "WEB", false);
        seed(jdbc, 23, "fixture-other-market", OTHER_MARKET, "WEB", false);
        seed(jdbc, 24, "fixture-other-seller", OTHER_SELLER, "WEB", false);
        jdbc.update("UPDATE orders SET store_code='fixture-store-a' WHERE id=11");
        jdbc.update("UPDATE orders SET store_code='fixture-Store-a' WHERE id=12");
        jdbc.update("UPDATE orders SET created_at='2026-02-03 12:30:00' WHERE id=10");
        jdbc.update("""
                INSERT INTO order_items(order_id,line_id,sku_id,qty,currency) VALUES
                (11,1,'fixture-own-item',1,'CNY'),(21,1,'fixture-other-item',1,'CNY')
                """);
        jdbc.update("""
                INSERT INTO order_status_history(order_id,from_status,to_status,change_reason) VALUES
                (11,'DRAFT','CONFIRMED','fixture-own-history'),(21,'DRAFT','CONFIRMED','fixture-other-history')
                """);
    }

    private static void seed(JdbcTemplate jdbc, long id, String number, TransactionScope scope, String channel, boolean deleted) {
        jdbc.update("""
                INSERT INTO orders(id,order_no,channel,status,customer_id,total_amount,currency,created_at,is_deleted)
                VALUES (?,?,?,'CONFIRMED',101,15.00,'CNY','2026-02-02 12:30:00',?)
                """, id, number, channel, deleted);
        if (scope != null) {
            jdbc.update("""
                    INSERT INTO order_ownership(order_id,order_no,tenant_id,maison_id,market_id,selling_legal_entity_id,version)
                    VALUES (?,?,?,?,?,?,0)
                    """, id, number, scope.tenantId().value(), scope.maisonId().value(),
                    scope.marketId().value(), scope.sellingLegalEntityId().value());
        }
    }

    private static void seedPayments(JdbcTemplate jdbc) {
        seedPayment(jdbc, 101, "shared-payment", 11L, SHARED_NUMBER, A);
        seedPayment(jdbc, 102, "shared-payment", 21L, SHARED_NUMBER, B);
        seedPayment(jdbc, 103, "foreign-scope", 11L, SHARED_NUMBER, B);
        seedPayment(jdbc, 104, "wrong-id", 99L, SHARED_NUMBER, A);
        seedPayment(jdbc, 105, "wrong-number-case", 11L, "FIXTURE-ORDER+A", A);
        seedPayment(jdbc, 106, "number-only", null, SHARED_NUMBER, A);
        seedPayment(jdbc, 107, "no-ownership", 11L, SHARED_NUMBER, null);
    }

    private static void seedSagas(JdbcTemplate jdbc) {
        seedSaga(jdbc, 301, A, 11L);
        seedSaga(jdbc, 302, B, 21L);
        seedSaga(jdbc, 303, null, null);
        seedSaga(jdbc, 304, A, 12L);
        seedSaga(jdbc, 305, A, null);
        jdbc.update("UPDATE saga_instances SET dry_run=CASE WHEN id=302 THEN 1 ELSE 0 END");
        jdbc.update("""
                INSERT INTO saga_steps(id,saga_instance_id,step_index,step_name,status,error_message)
                VALUES (7001,301,1,'await-payment','PENDING','private-fixture-error'),
                       (7002,301,0,'check-stock','COMPLETED',NULL),
                       (7003,302,0,'neighbor-only','PENDING',NULL),
                       (7004,303,0,'legacy-only','PENDING',NULL),
                       (7005,305,0,'unlinked-only','PENDING',NULL)
                """);
        var overflowSteps = new ArrayList<Object[]>();
        for (int index = 0; index <= 200; index++) {
            overflowSteps.add(new Object[]{304, index, "fixture-step-" + index});
        }
        jdbc.batchUpdate("INSERT INTO saga_steps(saga_instance_id,step_index,step_name) VALUES (?,?,?)", overflowSteps);
    }

    private static void assertSagaLookupFailureKeepsOrder(ServletWebServerApplicationContext management, JdbcTemplate jdbc) throws Exception {
        jdbc.execute("RENAME TABLE order_saga_link TO order_saga_link_fixture_hidden");
        try {
            var order = successful(get(management, FROZEN + "/11", "operator-a"));
            assertThat(order.path("id").asLong()).isEqualTo(11L);
            assertThat(order.path("saga").path("status").asText()).isEqualTo("UNAVAILABLE");
            assertThat(order.path("saga").has("workflows")).isFalse();
        } finally {
            jdbc.execute("RENAME TABLE order_saga_link_fixture_hidden TO order_saga_link");
        }
        var restored = successful(get(management, FROZEN + "/11", "operator-a"));
        assertThat(restored.path("saga").path("workflows")).extracting(row -> row.path("id").asLong()).containsExactly(301L);
    }

    private static void verifyLogistics(ServletWebServerApplicationContext management, ServletWebServerApplicationContext commerce,
                                        String readBearer, String tokenA, String tokenB) throws Exception {
        var initial = successful(get(management, FROZEN + "/11", "operator-a")).required("logistics");
        assertThat(initial.path("status").asText()).isEqualTo("NO_OBSERVATIONS");
        var client = HttpClient.newHttpClient();
        String queryA = "?tenant=tenant-a&maison=maison-a&market=cn&seller=seller-a";
        String queryB = queryA.replace("tenant-a", "tenant-b");
        String base = origin(commerce) + "/internal/commerce/order-logistics/";
        String own = base + "11/observations" + queryA;
        String event = """
                {"eventId":"018f3b2e-7c8d-7e8f-9a0b-1c2d3e4f5a6b","orderNumber":"fixture-order+A",
                 "shipmentId":"fixture-parcel-a","carrier":"fixture-carrier","kind":"SHIPPED","occurredAt":"2026-12-09T23:00:00.123456Z"}
                """;
        assertThat(logisticsPost(client, own, readBearer, event)).isEqualTo(403);
        assertThat(logisticsPost(client, base + "21/observations" + queryB, tokenA, event)).isEqualTo(401);
        assertThat(logisticsPost(client, own + "&tenant=tenant-a", tokenA, event)).isEqualTo(400);
        assertThat(logisticsPost(client, own, tokenA, event.replace("fixture-order+A", "FIXTURE-ORDER+A"))).isEqualTo(404);
        assertThat(logisticsPost(client, own, tokenA, event.replace("0.123456Z", "0.1234567Z"))).isEqualTo(400);

        var pending = new ArrayList<CompletableFuture<HttpResponse<Void>>>();
        for (int attempt = 0; attempt < 12; attempt++) {
            pending.add(client.sendAsync(logisticsRequest(own, tokenA, event), HttpResponse.BodyHandlers.discarding()));
        }
        for (var reply : pending) {
            assertThat(reply.get(15, TimeUnit.SECONDS).statusCode()).isEqualTo(204);
        }
        assertThat(logisticsPost(client, own, tokenA, event.replace("fixture-parcel-a", "conflicting-parcel"))).isEqualTo(409);
        assertThat(logisticsPost(client, base + "12/observations" + queryA, tokenA,
                event.replace("fixture-order+A", "fixture-own-second"))).isEqualTo(409);
        assertThat(logisticsPost(client, base + "21/observations" + queryB, tokenB,
                event.replace("fixture-parcel-a", "fixture-parcel-b"))).isEqualTo(204);
        assertThat(logisticsPost(client, own, tokenA, event.replace("f5a6b", "f5a6c")
                .replace("SHIPPED", "DELIVERED").replace("23:00:00", "23:05:00"))).isEqualTo(204);

        var timeline = successful(get(management, FROZEN + "/11", "operator-a")).required("logistics");
        assertThat(timeline.path("status").asText()).isEqualTo("AVAILABLE");
        assertThat(timeline.path("observations")).extracting(row -> row.path("kind").asText()).containsExactly("DELIVERED", "SHIPPED");
        assertThat(timeline.path("observations")).extracting(row -> row.path("shipmentId").asText())
                .containsExactly("fixture-parcel-a", "fixture-parcel-a");
        assertThat(timeline.path("observations").get(1).path("occurredAt").asText()).isEqualTo("2026-12-09T23:00:00.123456Z");
        var b = successful(get(management, FROZEN + "/21", "operator-b")).required("logistics");
        assertThat(b.path("observations")).extracting(row -> row.path("shipmentId").asText()).containsExactly("fixture-parcel-b");
        assertThat(commerce.getBean(JdbcTemplate.class).queryForObject("SELECT COUNT(*) FROM order_logistics_observation", Integer.class))
                .isEqualTo(3);
        assertThat(successful(get(management, FROZEN + "/11", "operator-a")).path("status").asText()).isEqualTo("CONFIRMED");
        var jdbc = commerce.getBean(JdbcTemplate.class);
        jdbc.execute("RENAME TABLE order_logistics_observation TO order_logistics_fixture_hidden");
        try {
            var order = successful(get(management, FROZEN + "/11", "operator-a"));
            assertThat(order.path("id").asLong()).isEqualTo(11L);
            assertThat(order.path("logistics").path("status").asText()).isEqualTo("UNAVAILABLE");
            assertThat(order.path("logistics").has("observations")).isFalse();
        } finally {
            jdbc.execute("RENAME TABLE order_logistics_fixture_hidden TO order_logistics_observation");
        }
        var restored = successful(get(management, FROZEN + "/11", "operator-a"));
        assertThat(restored.path("logistics").path("observations").size()).isEqualTo(2);
    }

    private static HttpRequest logisticsRequest(String uri, String bearer, String body) {
        return HttpRequest.newBuilder(URI.create(uri)).timeout(Duration.ofSeconds(12))
                .header("Authorization", bearer).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private static int logisticsPost(HttpClient client, String uri, String bearer, String body) throws Exception {
        return client.send(logisticsRequest(uri, bearer, body), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private static void seedSaga(JdbcTemplate jdbc, long id, TransactionScope scope, Long orderId) {
        jdbc.update("INSERT INTO saga_instances(id,saga_key,saga_type,status,payload) VALUES (?,?,'CHECKOUT','PENDING',?)",
                id, "private-fixture-key-" + id, "{\"orderId\":11,\"private-fixture\":true}");
        if (scope != null) {
            jdbc.update("INSERT INTO saga_instance_ownership VALUES (?,?,?,?,?,0)", id, scope.tenantId().value(),
                    scope.maisonId().value(), scope.marketId().value(), scope.sellingLegalEntityId().value());
        }
        if (orderId != null) {
            jdbc.update("INSERT INTO order_saga_link VALUES (?,?,?,?,?,?)", id, orderId, scope.tenantId().value(),
                    scope.maisonId().value(), scope.marketId().value(), scope.sellingLegalEntityId().value());
        }
    }

    private static void seedPayment(JdbcTemplate jdbc, long id, String number, Long orderId, String orderNumber, TransactionScope scope) {
        jdbc.update("""
                INSERT INTO payments(id,payment_no,order_id,order_no,amount,currency,status,paid_at,pbl_token)
                VALUES (?,?,?,?,15.00,'CNY','CAPTURED','2026-02-02 12:30:00','fixture-private-psp')
                """, id, number, orderId, orderNumber);
        long refundId = id + 100;
        String refundNo = "refund-" + number;
        jdbc.update("INSERT INTO refunds(id,payment_id,refund_no,amount,currency,status) VALUES (?,?,?,1.00,'CNY','PENDING')",
                refundId, id, refundNo);
        if (scope != null) {
            jdbc.update("""
                    INSERT INTO payment_ownership(payment_id,payment_no,tenant_id,maison_id,market_id,selling_legal_entity_id,merchant_id,version)
                    VALUES (?,?,?,?,?,?,'fixture-shared-merchant',0)
                    """, id, number, scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(), scope.sellingLegalEntityId().value());
            jdbc.update("INSERT INTO refund_ownership(refund_id,original_payment_id,refund_no,tenant_id,version) VALUES (?,?,?,?,0)",
                    refundId, id, refundNo, scope.tenantId().value());
        }
    }

    private static ServletWebServerApplicationContext startPayment(Path keys, HttpServer verifier) {
        var settings = new ArrayList<>(List.of("--spring.config.name=payment-runtime", "--spring.profiles.active=test",
                PAYMENT_INBOUND + ".enabled=true", PAYMENT_INBOUND + ".authority.issuer=" + ISSUER,
                PAYMENT_INBOUND + ".authority.audience=" + PAYMENT_AUDIENCE,
                PAYMENT_INBOUND + ".authority.public-jwks-file=" + keys,
                PAYMENT_INBOUND + ".authority.verifier-url=http://127.0.0.1:" + verifier.getAddress().getPort() + "/payment-verify"));
        settings.addAll(operatorGrant(PAYMENT_INBOUND, 0, A, PAYMENT_SUBJECT));
        settings.addAll(operatorGrant(PAYMENT_INBOUND, 1, B, PAYMENT_SUBJECT));
        settings.add(PAYMENT_INBOUND + ".grants[0].order-only=true");
        settings.add(PAYMENT_INBOUND + ".grants[1].order-only=true");
        return (ServletWebServerApplicationContext) new SpringApplication(PaymentRuntimeApplication.class)
                .run(arguments(paymentDb, settings.toArray(String[]::new)));
    }

    private static ServletWebServerApplicationContext startCommerce(RSAKey key, AtomicInteger delegations) {
        var application = new SpringApplication(CommerceRuntimeApplication.class);
        application.addInitializers(context -> {
            var keys = new JWKSet(key.toPublicJWK());
            var bindings = new CommerceIdentitySource.Snapshot(List.of(
                    new CommerceIdentitySource.Binding(A.tenantId(), Kind.SERVICE, ISSUER, "orders-a", keys),
                    new CommerceIdentitySource.Binding(B.tenantId(), Kind.SERVICE, ISSUER, "orders-b", keys),
                    new CommerceIdentitySource.Binding(A.tenantId(), Kind.SERVICE, ISSUER, "logistics-a", keys),
                    new CommerceIdentitySource.Binding(B.tenantId(), Kind.SERVICE, ISSUER, "logistics-b", keys)));
            context.getBeanFactory().registerSingleton("identityFixture", new CommerceIdentitySource() {
                @Override public Optional<Snapshot> activeSnapshot() { return Optional.of(bindings); }
                @Override public TokenStatus status(Binding binding, String authorization, String subject) {
                    delegations.incrementAndGet();
                    return TokenStatus.ACTIVE;
                }
            });
        });
        var settings = new ArrayList<>(List.of("--spring.config.name=commerce-runtime", "--CE_COMMERCE_ROLE=commerce-api",
                "--ce.admin-order-read.enabled=true", "--ce.admin-order-read.saga-enabled=true",
                "--ce.admin-order-read.logistics-enabled=true", LOGISTICS + ".enabled=true"));
        settings.addAll(grant("--ce.admin-order-read", 0, A, "orders-a", "management-orders"));
        settings.addAll(grant("--ce.admin-order-read", 1, B, "orders-b", "management-orders"));
        settings.addAll(grant(LOGISTICS, 0, A, "logistics-a", "integration-logistics"));
        settings.addAll(grant(LOGISTICS, 1, B, "logistics-b", "integration-logistics"));
        return (ServletWebServerApplicationContext) application.run(arguments(commerceDb, settings.toArray(String[]::new)));
    }

    private static List<String> grant(String capability, int index, TransactionScope scope, String audience, String subject) {
        String prefix = capability + ".grants[" + index + "].";
        return List.of(prefix + "issuer=" + ISSUER, prefix + "subject=" + subject, prefix + "audience=" + audience,
                prefix + "tenant=" + scope.tenantId().value(), prefix + "maison=" + scope.maisonId().value(),
                prefix + "market=" + scope.marketId().value(), prefix + "seller=" + scope.sellingLegalEntityId().value());
    }

    private static List<String> operatorGrant(String capability, int index, TransactionScope scope, String subject) {
        String prefix = capability + ".grants[" + index + "].";
        return List.of(prefix + "subject=" + subject, prefix + "tenant=" + scope.tenantId().value(),
                prefix + "maison=" + scope.maisonId().value(), prefix + "market=" + scope.marketId().value(),
                prefix + "seller=" + scope.sellingLegalEntityId().value());
    }

    private static List<String> credentialBinding(String capability, int index, TransactionScope scope, Path file) {
        String prefix = capability + ".bindings[" + index + "].";
        return List.of(prefix + "tenant=" + scope.tenantId().value(), prefix + "maison=" + scope.maisonId().value(),
                prefix + "market=" + scope.marketId().value(), prefix + "seller=" + scope.sellingLegalEntityId().value(),
                prefix + "token-file=" + file);
    }

    private static HttpServer startAdminVerifier(AtomicInteger paymentReads) throws IOException {
        var verifier = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        verifier.createContext("/payment-verify", exchange -> {
            paymentReads.incrementAndGet();
            byte[] body = MAPPER.writeValueAsBytes(java.util.Map.of("active", true, "sub", PAYMENT_SUBJECT));
            try (exchange) {
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        verifier.createContext("/verify", exchange -> {
            try {
                String token = String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"));
                boolean recognized = token.startsWith("Bearer ") && !token.equals("Bearer unknown");
                String subject = recognized ? token.substring(7) : "";
                var identity = new LinkedHashMap<String, Object>();
                identity.put("active", recognized);
                if (recognized) {
                    identity.put("sub", subject);
                    identity.put("roles", List.of(switch (subject) {
                        case "group", "draft-author" -> "sys_admin";
                        case "no-permission" -> "integrator";
                        case "no-payment-role" -> "cs_ext";
                        default -> "ops";
                    }));
                    identity.put("channel_scope", "no-channel".equals(subject) ? List.of() : List.of("WEB"));
                    identity.put("store_scope", "store-operator".equals(subject) ? List.of("fixture-store-a") : List.of());
                    identity.put("brand_scope", List.of());
                    if (!"no-scope".equals(subject)) {
                        identity.put(AdminActiveScope.VERIFIED_FIELD, AdminActiveScope.encode("operator-b".equals(subject) ? B : A));
                    }
                }
                byte[] body = MAPPER.writeValueAsBytes(identity);
                exchange.sendResponseHeaders(recognized ? 200 : 401, body.length);
                exchange.getResponseBody().write(body);
            } finally {
                exchange.close();
            }
        });
        verifier.start();
        return verifier;
    }

    private static String serviceToken(RSAKey key, String audience) throws Exception {
        return serviceToken(key, audience, "management-orders");
    }

    private static String serviceToken(RSAKey key, String audience, String subject) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).audience(audience).subject(subject)
                .expirationTime(Date.from(Instant.now().plusSeconds(180))).jwtID(UUID.randomUUID().toString()).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return "Bearer " + jwt.serialize();
    }

    private static String paymentToken(RSAKey key, TransactionScope scope) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).audience(PAYMENT_AUDIENCE).subject(PAYMENT_SUBJECT)
                .claim("tenant_id", scope.tenantId().value()).expirationTime(Date.from(Instant.now().plusSeconds(180)))
                .jwtID(UUID.randomUUID().toString()).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static TransactionScope scope(String tenant, String maison, String market, String seller) {
        return new TransactionScope(new TenantId(tenant), new MaisonId(maison), new MarketId(market), new SellingLegalEntityId(seller));
    }

    private static String[] arguments(MySQLContainer<?> db, String... extra) {
        var arguments = new ArrayList<>(List.of("--server.port=0", "--server.address=127.0.0.1",
                "--spring.datasource.url=" + db.getJdbcUrl(), "--spring.datasource.username=" + db.getUsername(),
                "--spring.datasource.password=" + db.getPassword(), "--spring.rabbitmq.host=" + broker.getHost(),
                "--spring.rabbitmq.port=" + broker.getAmqpPort(), "--spring.rabbitmq.username=" + broker.getAdminUsername(),
                "--spring.rabbitmq.password=" + broker.getAdminPassword()));
        arguments.addAll(List.of(extra));
        return arguments.toArray(String[]::new);
    }

    private static String origin(ServletWebServerApplicationContext app) {
        return "http://127.0.0.1:" + app.getWebServer().getPort();
    }

    private static HttpResponse<String> get(ServletWebServerApplicationContext app, String path, String subject) throws Exception {
        return getBearer(app, path, "Bearer " + subject, "ADMIN");
    }

    private static HttpResponse<String> getBearer(ServletWebServerApplicationContext app, String path, String bearer) throws Exception {
        return getBearer(app, path, bearer, null);
    }

    private static HttpResponse<String> getBearer(ServletWebServerApplicationContext app, String path, String bearer,
            String channel) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(origin(app) + path)).timeout(Duration.ofSeconds(12))
                .header("Authorization", bearer);
        if (channel != null) {
            request.header("X-Channel", channel);
        }
        return HttpClient.newHttpClient().send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode successful(HttpResponse<String> response) throws IOException {
        return successfulBody(response).required("data");
    }

    private static JsonNode successfulBody(HttpResponse<String> response) throws IOException {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        return MAPPER.readTree(response.body());
    }
}
