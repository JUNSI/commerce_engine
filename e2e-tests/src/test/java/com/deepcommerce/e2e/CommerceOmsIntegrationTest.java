package com.deepcommerce.e2e;

import com.deepcommerce.adapterframework.operation.ExternalObservation;
import com.deepcommerce.adapterframework.operation.OmsCommand;
import com.deepcommerce.adapterframework.operation.OmsConnectorBinding;
import com.deepcommerce.adapterframework.operation.OmsOperationConnector;
import com.deepcommerce.adapterframework.operation.OmsOperationRequest;
import com.deepcommerce.adapterframework.operation.OperationScope;
import com.deepcommerce.adapterframework.operation.OperationSource;
import com.deepcommerce.adapterframework.operation.OperationStatus;
import com.deepcommerce.apps.commerce.CommerceRuntimeApplication;
import com.deepcommerce.apps.commerce.oms.CommerceOmsCredentials;
import com.deepcommerce.apps.commerce.oms.CommerceOmsCredentials.Operation;
import com.deepcommerce.apps.commerce.oms.CommerceOmsGateway;
import com.deepcommerce.apps.commerce.oms.CommerceOmsGateway.Command;
import com.deepcommerce.apps.commerce.oms.CommerceOmsGateway.Status;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.ownership.SellingScopeAssignments;
import com.deepcommerce.apps.integration.IntegrationRuntimeApplication;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.math.BigDecimal;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class CommerceOmsIntegrationTest {
    private static final String ISSUER = "https://commerce-oms.fixture.invalid";
    private static final String AUDIENCE = "integration-oms-fixture";
    private static final String CONNECTOR = "local-oms";
    private static final String ORDER_NUMBER = "fixture-oms-owned-order";
    private static final String REJECTED_ORDER_NUMBER = "fixture-oms-rejected-order";
    private static final TransactionScope SCOPE = new TransactionScope(new TenantId("tenant-a"), new MaisonId("maison-a"),
            new MarketId("cn"), new SellingLegalEntityId("seller-a"));

    @Container static final MySQLContainer<?> commerceDb = new MySQLContainer<>("mysql:8.0").withDatabaseName("oms_commerce");
    @Container static final MySQLContainer<?> integrationDb = new MySQLContainer<>("mysql:8.0").withDatabaseName("oms_integration");
    @Container static final RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:3.12-alpine");

    @Test
    void commerceQueriesTheOriginalResultAfterTheIntegrationReplyIsLost(@TempDir Path temp) throws Exception {
        var key = new RSAKeyGenerator(2048).keyID("oms-fixture-key").generate();
        Path jwks = Files.writeString(temp.resolve("oms-public.json"), new JWKSet(key.toPublicJWK()).toString());
        String handoff = token(key, "commerce-workflow");
        String query = token(key, "commerce-reconciliation");
        var dispatched = new AtomicInteger();
        var accepted = new AtomicReference<String>();
        var originalQueries = new CopyOnWriteArrayList<String>();
        var fixture = startVerifier(Map.of(handoff, "commerce-workflow", query, "commerce-reconciliation"));
        try (var integration = startIntegration(jwks, fixture.getAddress().getPort(), dispatched, accepted, originalQueries)) {
            int integrationPort = ((ServletWebServerApplicationContext) integration).getWebServer().getPort();
            var rewrite = new AtomicBoolean(false);
            var forwardedHandoffs = new AtomicInteger();
            var relay = startRelay(integrationPort, rewrite, forwardedHandoffs);
            try {
                Command command;
                String originalReference;
                try (var commerce = startCommerce(relay.getAddress().getPort(), handoff, query)) {
                    var gateway = commerce.getBean(CommerceOmsGateway.class);
                    var ownership = commerce.getBean(CommerceOwnershipOperations.class);
                    long orderId = createOrder(ownership, ORDER_NUMBER);
                    command = new Command(SCOPE, orderId, CONNECTOR, UUID.randomUUID());
                    var wrongMaison = new TransactionScope(SCOPE.tenantId(), new MaisonId("other-maison"), SCOPE.marketId(), SCOPE.sellingLegalEntityId());
                    var wrongTenant = new TransactionScope(new TenantId("other-tenant"), SCOPE.maisonId(), SCOPE.marketId(), SCOPE.sellingLegalEntityId());
                    var wrongMarket = new TransactionScope(SCOPE.tenantId(), SCOPE.maisonId(), new MarketId("other-market"), SCOPE.sellingLegalEntityId());
                    var wrongSeller = new TransactionScope(SCOPE.tenantId(), SCOPE.maisonId(), SCOPE.marketId(), new SellingLegalEntityId("other-seller"));
                    for (var scope : List.of(wrongMaison, wrongTenant, wrongMarket, wrongSeller)) {
                        var refused = new Command(scope, orderId, CONNECTOR, command.workflowCommandId());
                        assertThatThrownBy(() -> gateway.handoff(refused)).isInstanceOfSatisfying(DcException.class,
                                error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.ORDER_NOT_FOUND));
                        assertThatThrownBy(() -> gateway.queryOriginal(refused, UUID.randomUUID(), null)).isInstanceOfSatisfying(DcException.class,
                                error -> assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.ORDER_NOT_FOUND));
                    }
                    var tx = new TransactionTemplate(commerce.getBean(PlatformTransactionManager.class));
                    assertThatThrownBy(() -> tx.execute(status -> gateway.handoff(command))).isInstanceOf(IllegalStateException.class);
                    assertThat(forwardedHandoffs.get()).isZero();

                    var unknown = gateway.handoff(command);
                    assertThat(unknown.status()).isEqualTo(Status.UNKNOWN);
                    assertThat(unknown.externalOperationId()).isNull();
                    assertThat(unknown.requestReference()).isEqualTo(accepted.get());
                    assertThat(dispatched.get()).isOne();
                    originalReference = unknown.requestReference();
                }

                try (var restarted = startCommerce(relay.getAddress().getPort(), handoff, query)) {
                    var gateway = restarted.getBean(CommerceOmsGateway.class);
                    var recoveredCommand = new Command(SCOPE, command.orderId(), CONNECTOR, command.workflowCommandId());
                    UUID queryId = UUID.randomUUID();
                    var resolved = gateway.queryOriginal(recoveredCommand, queryId, null);
                    assertThat(resolved.status()).isEqualTo(Status.SUCCEEDED);
                    assertThat(resolved.source()).isEqualTo(CommerceOmsGateway.Source.FIXTURE);
                    assertThat(resolved.originalRequestReference()).isEqualTo(originalReference);
                    assertThat(resolved.requestReference()).isNotEqualTo(originalReference);
                    assertThat(resolved.externalOperationId()).isEqualTo("fixture-external-id");

                    rewrite.set(true);
                    var mismatched = gateway.queryOriginal(recoveredCommand, queryId, resolved.externalOperationId());
                    assertThat(mismatched.status()).isEqualTo(Status.UNAVAILABLE);
                    assertThat(mismatched.externalOperationId()).isNull();
                    assertThat(originalQueries).containsExactly(originalReference, originalReference);
                    assertThat(dispatched.get()).isOne();
                    assertThat(forwardedHandoffs.get()).isOne();

                    rewrite.set(false);
                    long rejectedId = createOrder(restarted.getBean(CommerceOwnershipOperations.class), REJECTED_ORDER_NUMBER);
                    var rejected = gateway.handoff(new Command(SCOPE, rejectedId, CONNECTOR, UUID.randomUUID()));
                    assertThat(rejected.status()).isEqualTo(Status.REJECTED);
                    assertThat(rejected.source()).isEqualTo(CommerceOmsGateway.Source.FIXTURE);
                    assertThat(rejected.reasonCode()).isEqualTo("FIXTURE_REJECTED");
                    assertThat(rejected.externalOperationId()).isNull();
                    assertThat(rejected.requestReference()).isNotEqualTo(originalReference);
                    assertThat(dispatched.get()).isEqualTo(2);
                    assertThat(forwardedHandoffs.get()).isEqualTo(2);
                    assertThat(accepted.get()).isEqualTo(originalReference);
                    assertThat(originalQueries).containsExactly(originalReference, originalReference);
                }
            } finally {
                relay.stop(0);
            }
        } finally {
            fixture.stop(0);
        }
    }

    private static long createOrder(CommerceOwnershipOperations ownership, String number) {
        var order = new Order();
        order.setOrderNo(number);
        order.setChannel("WEB");
        order.setStatus("CONFIRMED");
        order.setTotalAmount(new BigDecimal("12.34"));
        order.setCurrency("CNY");
        return ownership.saveNewOrder(SCOPE.tenantId(), SCOPE, order).getId();
    }

    private static ConfigurableApplicationContext startIntegration(Path jwks, int verifierPort, AtomicInteger dispatched,
            AtomicReference<String> accepted, List<String> queries) {
        var app = new SpringApplication(IntegrationRuntimeApplication.class);
        app.addInitializers(context -> context.getBeanFactory().registerSingleton("omsFixtureRoute", new OmsConnectorBinding(
                new OperationScope(SCOPE.tenantId().value(), CONNECTOR), new OmsOperationConnector() {
                    @Override public String vendor() { return CONNECTOR; }
                    @Override public OperationSource source() { return OperationSource.FIXTURE; }
                    @Override public ExternalObservation observe(OmsOperationRequest request) {
                        if (request.command() instanceof OmsCommand.Handoff command) {
                            dispatched.incrementAndGet();
                            if (REJECTED_ORDER_NUMBER.equals(command.orderReference())) {
                                return new ExternalObservation(OperationStatus.REJECTED, null, "FIXTURE_REJECTED");
                            }
                            assertThat(command.orderReference()).isEqualTo(ORDER_NUMBER);
                            accepted.set(request.requestReference());
                        } else {
                            var original = (OmsCommand.QueryOriginal) request.command();
                            queries.add(original.originalRequestReference());
                            if (!original.originalRequestReference().equals(accepted.get())) {
                                return new ExternalObservation(OperationStatus.UNKNOWN, null, "FIXTURE_REFERENCE_UNKNOWN");
                            }
                        }
                        return new ExternalObservation(OperationStatus.SUCCEEDED, "fixture-external-id", "FIXTURE_ACCEPTED");
                    }
                })));
        String prefix = "--ce.oms.internal.authorities[0].";
        var settings = new ArrayList<>(List.of("--spring.config.name=integration-runtime", "--spring.profiles.active=test",
                "--ce.oms.internal.enabled=true", "--ce.adapters.allow-fixtures=true",
                prefix + "issuer=" + ISSUER, prefix + "audience=" + AUDIENCE, prefix + "public-jwks-file=" + jwks,
                prefix + "verifier-url=http://127.0.0.1:" + verifierPort + "/verify"));
        for (int i = 0; i < 2; i++) {
            String grant = prefix + "grants[" + i + "].";
            settings.addAll(List.of(grant + "tenant=" + SCOPE.tenantId().value(), grant + "connector=" + CONNECTOR,
                    i == 0 ? grant + "subject=commerce-workflow" : grant + "subject=commerce-reconciliation",
                    i == 0 ? grant + "handoff=true" : grant + "query=true"));
        }
        return app.run(arguments(integrationDb, settings.toArray(String[]::new)));
    }

    private static ConfigurableApplicationContext startCommerce(int relayPort, String handoff, String query) {
        var app = new SpringApplication(CommerceRuntimeApplication.class);
        app.addInitializers(context -> {
            context.getBeanFactory().registerSingleton("sellingScopeFixture", (SellingScopeAssignments) () ->
                    Optional.of(new SellingScopeAssignments.Snapshot(Set.of(SCOPE))));
            context.getBeanFactory().registerSingleton("omsCredentialsFixture", (CommerceOmsCredentials) (scope, connector, operation) -> {
                assertThat(scope).isEqualTo(SCOPE);
                assertThat(connector).isEqualTo(CONNECTOR);
                return Optional.of(operation == Operation.HANDOFF ? handoff : query);
            });
        });
        return app.run(arguments(commerceDb, "--spring.config.name=commerce-runtime", "--spring.profiles.active=commerce-api,test",
                "--ce.oms.integration.origin=http://127.0.0.1:" + relayPort, "--ce.oms.integration.allow-fixtures=true"));
    }

    private static HttpServer startVerifier(Map<String, String> actors) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var mapper = new ObjectMapper();
        server.createContext("/verify", exchange -> {
            try (exchange) {
                String subject = actors.get(exchange.getRequestHeaders().getFirst("Authorization"));
                byte[] body = mapper.writeValueAsBytes(subject == null ? Map.of("active", false, "error", "TOKEN_REVOKED")
                        : Map.of("active", true, "sub", subject));
                exchange.sendResponseHeaders(subject == null ? 401 : 200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        return server;
    }

    private static HttpServer startRelay(int integrationPort, AtomicBoolean rewrite, AtomicInteger handoffs) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var client = HttpClient.newHttpClient();
        var mapper = new ObjectMapper();
        String base = "/internal/integration/oms/" + CONNECTOR;
        server.createContext(base, exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + integrationPort + path))
                        .header("Authorization", exchange.getRequestHeaders().getFirst("Authorization"))
                        .header("Content-Type", "application/json").timeout(Duration.ofSeconds(5))
                        .POST(HttpRequest.BodyPublishers.ofByteArray(exchange.getRequestBody().readAllBytes())).build();
                var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                if (path.endsWith("/handoffs") && handoffs.incrementAndGet() == 1) {
                    return;
                }
                byte[] body = response.body();
                if (rewrite.get() && response.statusCode() == 200) {
                    ObjectNode mismatch = (ObjectNode) mapper.readTree(body);
                    mismatch.put("requestReference", "wrong-fixture-reference");
                    body = mapper.writeValueAsBytes(mismatch);
                }
                response.headers().firstValue("X-CE-Oms-Operation")
                        .ifPresent(value -> exchange.getResponseHeaders().set("X-CE-Oms-Operation", value));
                response.headers().firstValue("Content-Type")
                        .ifPresent(value -> exchange.getResponseHeaders().set("Content-Type", value));
                exchange.sendResponseHeaders(response.statusCode(), body.length);
                exchange.getResponseBody().write(body);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        return server;
    }

    private static String token(RSAKey key, String actor) throws Exception {
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(ISSUER).audience(AUDIENCE).subject(actor)
                        .claim("tenant_id", SCOPE.tenantId().value()).jwtID(UUID.randomUUID().toString())
                        .expirationTime(Date.from(Instant.now().plusSeconds(180))).build());
        token.sign(new RSASSASigner(key));
        return "Bearer " + token.serialize();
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
}
