package com.deepcommerce.apps.integration;

import com.deepcommerce.adapterframework.operation.ConnectorFault;
import com.deepcommerce.adapterframework.operation.ExternalObservation;
import com.deepcommerce.adapterframework.operation.OmsCommand;
import com.deepcommerce.adapterframework.operation.OmsConnectorBinding;
import com.deepcommerce.adapterframework.operation.OmsOperationConnector;
import com.deepcommerce.adapterframework.operation.OmsOperationRequest;
import com.deepcommerce.adapterframework.operation.OperationScope;
import com.deepcommerce.adapterframework.operation.OperationSource;
import com.deepcommerce.adapterframework.operation.OperationStatus;
import com.deepcommerce.platform.AbstractIntegrationTest;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = IntegrationRuntimeApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(IntegrationOmsEndpointTest.FixtureConfiguration.class)
class IntegrationOmsEndpointTest extends AbstractIntegrationTest {
    private static final String ISSUER = "https://ce-identity.fixture.invalid";
    private static final String AUDIENCE = "integration-oms-fixture";
    private static final String CONNECTOR = "fixture-oms";
    private static final String TENANT = "tenant-a";
    private static final String BASE_PATH = "/internal/integration/oms/" + CONNECTOR;
    private static final String HANDOFF = "{\"requestReference\":\"original-1\",\"orderReference\":\"fixture-order\"}";
    private static final Map<String, OnlineResponse> onlineResponses = new ConcurrentHashMap<>();
    private static final Map<OperationScope, String> accepted = new ConcurrentHashMap<>();
    private static final AtomicInteger dispatches = new AtomicInteger();
    private static HttpServer online;
    private static Path jwks;
    private static RSAKey key;

    @Autowired TestRestTemplate http;

    record OnlineResponse(int status, String body) {}

    @DynamicPropertySource
    static void authorizeService(DynamicPropertyRegistry properties) throws Exception {
        key = new RSAKeyGenerator(2048).keyID("fixture-oms-key").generate();
        jwks = Files.createTempFile("integration-oms-public-fixture", ".json");
        Files.writeString(jwks, new JWKSet(key.toPublicJWK()).toString());
        online = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        online.createContext("/verify", exchange -> {
            try (exchange) {
                var response = onlineResponses.getOrDefault(exchange.getRequestHeaders().getFirst("Authorization"),
                        new OnlineResponse(401, "{\"active\":false,\"error\":\"TOKEN_REVOKED\"}"));
                byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(response.status(), body.length);
                exchange.getResponseBody().write(body);
            }
        });
        online.start();
        properties.add("ce.oms.internal.enabled", () -> true);
        properties.add("ce.adapters.allow-fixtures", () -> true);
        String prefix = "ce.oms.internal.authorities[0].";
        properties.add(prefix + "issuer", () -> ISSUER);
        properties.add(prefix + "audience", () -> AUDIENCE);
        properties.add(prefix + "verifier-url", () -> "http://127.0.0.1:" + online.getAddress().getPort() + "/verify");
        properties.add(prefix + "public-jwks-file", () -> jwks.toString());
        grant(properties, prefix + "grants[0].", "commerce-worker", true);
        grant(properties, prefix + "grants[1].", "reconciliation-worker", false);
    }

    private static void grant(DynamicPropertyRegistry properties, String prefix, String subject, boolean handoff) {
        properties.add(prefix + "subject", () -> subject);
        properties.add(prefix + "tenant", () -> TENANT);
        properties.add(prefix + "connector", () -> CONNECTOR);
        properties.add(prefix + "handoff", () -> handoff);
        properties.add(prefix + "query", () -> true);
    }

    @AfterAll
    static void releaseIdentityFixture() throws Exception {
        if (online != null) online.stop(0);
        if (jwks != null) Files.deleteIfExists(jwks);
    }

    @Test
    void lostHandoffRemainsUnknownAndOriginalQueryDoesNotRedispatch() throws Exception {
        int before = dispatches.get();
        String bearer = token("commerce-worker", TENANT, List.of(AUDIENCE), active("commerce-worker"));
        var handoff = post("/handoffs", bearer, HANDOFF, IntegrationOmsEndpoint.Result.class);
        assertThat(handoff.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(handoff.getHeaders().getFirst("X-CE-Oms-Operation")).isEqualTo("v1");
        assertThat(handoff.getHeaders().getCacheControl()).contains("no-store");
        assertThat(handoff.getBody()).isNotNull();
        assertThat(handoff.getBody().tenantId()).isEqualTo(TENANT);
        assertThat(handoff.getBody().connectorId()).isEqualTo(CONNECTOR);
        assertThat(handoff.getBody().requestReference()).isEqualTo("original-1");
        assertThat(handoff.getBody().status()).isEqualTo(OperationStatus.UNKNOWN);
        assertThat(handoff.getBody().externalOperationId()).isNull();
        assertThat(handoff.getBody().source()).isEqualTo(OperationSource.FIXTURE);
        assertThat(handoff.getBody().observedAt()).isNotNull();
        String queryBearer = token("reconciliation-worker", TENANT, List.of(AUDIENCE), active("reconciliation-worker"));
        var query = post("/original-results", queryBearer,
                "{\"requestReference\":\"lookup-1\",\"originalRequestReference\":\"original-1\"}", IntegrationOmsEndpoint.Result.class);
        assertThat(query.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(query.getBody()).isNotNull();
        assertThat(query.getBody().status()).isEqualTo(OperationStatus.SUCCEEDED);
        assertThat(query.getBody().requestReference()).isEqualTo("lookup-1");
        assertThat(query.getBody().originalRequestReference()).isEqualTo("original-1");
        assertThat(query.getBody().externalOperationId()).isEqualTo("fixture-external-1");
        assertThat(dispatches.get()).isEqualTo(before + 1);
        assertThat(accepted).containsOnlyKeys(new OperationScope(TENANT, CONNECTOR));
    }

    @Test
    void refusesInvalidScopeIdentityAndPayloadBeforeProviderDispatch() throws Exception {
        int before = dispatches.get();
        String allowed = token("commerce-worker", TENANT, List.of(AUDIENCE), active("commerce-worker"));
        String otherTenant = token("commerce-worker", "tenant-b", List.of(AUDIENCE), active("commerce-worker"));
        String readOnly = token("reconciliation-worker", TENANT, List.of(AUDIENCE), active("reconciliation-worker"));
        String multiAudience = token("commerce-worker", TENANT, List.of(AUDIENCE, "other-service"), active("commerce-worker"));
        String wrongSubject = token("foreign-service", TENANT, List.of(AUDIENCE), active("foreign-service"));
        String duplicateStatus = token("commerce-worker", TENANT, List.of(AUDIENCE),
                new OnlineResponse(200, "{\"active\":false,\"active\":true,\"sub\":\"commerce-worker\"}"));
        String trailingStatus = token("commerce-worker", TENANT, List.of(AUDIENCE),
                new OnlineResponse(200, active("commerce-worker").body() + "{}"));
        String revoked = token("commerce-worker", TENANT, List.of(AUDIENCE), null);
        String offline = token("commerce-worker", TENANT, List.of(AUDIENCE), new OnlineResponse(503, "{}"));
        assertThat(post("/handoffs", null, HANDOFF, String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(post("/handoffs", multiAudience, HANDOFF, String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(post("/handoffs", revoked, HANDOFF, String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(post("/handoffs", otherTenant, HANDOFF, String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post("/handoffs", readOnly, HANDOFF, String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post("/handoffs", wrongSubject, HANDOFF, String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post("/handoffs", duplicateStatus, HANDOFF, String.class).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(post("/handoffs", trailingStatus, HANDOFF, String.class).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(post("/handoffs", offline, HANDOFF, String.class).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(post("/handoffs", allowed, HANDOFF.replace("\"orderReference\"", "\"tenantId\""), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/handoffs", allowed, HANDOFF.replace("\"fixture-order\"", "123"), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/handoffs", allowed, HANDOFF.substring(0, HANDOFF.length() - 1) + ",\"orderReference\":\"duplicate\"}", String.class)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(dispatches.get()).isEqualTo(before);
    }

    private <T> ResponseEntity<T> post(String path, String bearer, String body, Class<T> type) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Tenant-Id", "tenant-b");
        if (bearer != null) headers.set(HttpHeaders.AUTHORIZATION, bearer);
        return http.postForEntity(BASE_PATH + path, new HttpEntity<>(body, headers), type);
    }

    private static OnlineResponse active(String subject) {
        return new OnlineResponse(200, "{\"active\":true,\"sub\":\"" + subject + "\"}");
    }

    private static String token(String subject, String tenant, List<String> audience, OnlineResponse response) throws Exception {
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(ISSUER).audience(audience).subject(subject).claim("tenant_id", tenant)
                        .jwtID(UUID.randomUUID().toString()).expirationTime(Date.from(Instant.now().plusSeconds(90))).build());
        token.sign(new RSASSASigner(key));
        String bearer = "Bearer " + token.serialize();
        if (response != null) onlineResponses.put(bearer, response);
        return bearer;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixtureConfiguration {
        @Bean OmsConnectorBinding tenantAConnector() { return connector(TENANT); }
        @Bean OmsConnectorBinding tenantBConnector() { return connector("tenant-b"); }

        private OmsConnectorBinding connector(String tenant) {
            return new OmsConnectorBinding(new OperationScope(tenant, CONNECTOR), new OmsOperationConnector() {
                @Override public String vendor() { return CONNECTOR; }
                @Override public OperationSource source() { return OperationSource.FIXTURE; }
                @Override public ExternalObservation observe(OmsOperationRequest request) {
                    if (request.command() instanceof OmsCommand.Handoff) {
                        dispatches.incrementAndGet();
                        accepted.put(request.scope(), request.requestReference());
                        throw new ConnectorFault(ConnectorFault.Kind.UNCERTAIN);
                    }
                    var query = (OmsCommand.QueryOriginal) request.command();
                    if (query.originalRequestReference().equals(accepted.get(request.scope()))) {
                        return new ExternalObservation(OperationStatus.SUCCEEDED, "fixture-external-1", "FIXTURE_RESULT");
                    }
                    return new ExternalObservation(OperationStatus.UNKNOWN, null, "FIXTURE_NOT_CONFIRMED");
                }
            });
        }
    }
}
