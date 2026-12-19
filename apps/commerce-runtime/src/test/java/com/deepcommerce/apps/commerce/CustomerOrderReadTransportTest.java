package com.deepcommerce.apps.commerce;

import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.*;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.ownership.SellingScopeAssignments;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.proto.order.GetOrderRequest;
import com.deepcommerce.proto.order.OrderServiceGrpc;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.grpc.Grpc;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.TlsChannelCredentials;
import io.grpc.stub.MetadataUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.File;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(classes = {CommerceRuntimeApplication.class, CustomerOrderReadTransportTest.Trust.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.config.name=commerce-runtime", "spring.main.web-application-type=servlet",
                "ce.commerce.order-read.grpc.enabled=true", "ce.commerce.order-read.grpc.port=0"})
@ActiveProfiles("commerce-api")
class CustomerOrderReadTransportTest extends CommerceRuntimeFixture {
    private static File certificate;

    @org.springframework.test.context.DynamicPropertySource
    static void tls(org.springframework.test.context.DynamicPropertyRegistry registry) throws Exception {
        var dir = java.nio.file.Files.createTempDirectory("ce-order-grpc-").toFile();
        certificate = new File(dir, "localhost.crt");
        var key = new File(dir, "localhost.key");
        dir.deleteOnExit();
        certificate.deleteOnExit();
        key.deleteOnExit();
        var generate = new ProcessBuilder("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes",
                "-keyout", key.getPath(), "-out", certificate.getPath(), "-days", "1",
                "-subj", "/CN=localhost", "-addext", "subjectAltName=DNS:localhost")
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        if (!generate.waitFor(30, TimeUnit.SECONDS) || generate.exitValue() != 0) {
            generate.destroyForcibly();
            throw new IllegalStateException("Could not create test TLS credentials");
        }
        registry.add("ce.commerce.order-read.grpc.certificate", certificate::getAbsolutePath);
        registry.add("ce.commerce.order-read.grpc.private-key", key::getAbsolutePath);
    }
    private static final String ISSUER = "https://issuer.example.invalid";
    private static final String NUMBER = "TestOrder-01";
    private static final TransactionScope SCOPE = TransactionScope.builder().tenantId("Tenant-A")
            .maisonId("Maison").marketId("FR").sellingEntityId("Seller").build();

    @TestConfiguration
    static class Trust {
        @Bean RSAKey signer() throws Exception { return new RSAKeyGenerator(2048).keyID("fixture").generate(); }

        @Bean SellingScopeAssignments assignments() {
            return () -> Optional.of(new SellingScopeAssignments.Snapshot(Set.of(SCOPE)));
        }

        @Bean CommerceIdentitySource trustSource(RSAKey signer) {
            return new CommerceIdentitySource() {
                public Optional<Snapshot> activeSnapshot() {
                    var reads = Set.of(new ReadGrant("René", ReadOperation.ORDER_READ, SCOPE),
                            new ReadGrant("Rene", ReadOperation.ORDER_READ, SCOPE));
                    var writes = Set.of(new WriteGrant("René", WriteOperation.ORDER_WRITE, SCOPE, 91L));
                    return Optional.of(new Snapshot(List.of(new Binding(SCOPE.tenantId(), Kind.CUSTOMER, ISSUER,
                            "shop", new JWKSet(signer.toPublicJWK()), reads, writes))));
                }
                public TokenStatus status(Binding binding, String token, String subject) { return TokenStatus.ACTIVE; }
            };
        }
    }

    @Autowired RSAKey signer;
    @Autowired CommerceIdentityVerifier identities;
    @Autowired CommerceOwnershipOperations ownership;
    @Autowired JdbcTemplate jdbc;
    @Autowired TestRestTemplate http;
    @Autowired PlatformTransactionManager manager;
    @Autowired Server grpc;

    private String token(String subject) throws Exception {
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signer.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(ISSUER).audience("shop").subject(subject)
                        .jwtID(UUID.randomUUID().toString()).expirationTime(Date.from(Instant.now().plusSeconds(120))).build());
        jwt.sign(new RSASSASigner(signer));
        return "Bearer " + jwt.serialize();
    }

    private void create(String owner) {
        var access = identities.authorizeWrite(owner, SCOPE.tenantId(), Kind.CUSTOMER, WriteOperation.ORDER_WRITE, SCOPE);
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            jdbc.update("INSERT INTO orders (order_no,channel,status,total_amount,currency,customer_id) "
                    + "VALUES (?,'WEB','DRAFT',42,'EUR',?)", NUMBER, access.customerId().orElseThrow());
            long id = jdbc.queryForObject("SELECT id FROM orders WHERE order_no=?", Long.class, NUMBER);
            ownership.saveNewOrder(id, NUMBER, access, SCOPE);
        });
    }

    private ResponseEntity<Map> get(String token, String tenant, String number) {
        var headers = new HttpHeaders();
        if (token != null) headers.add(HttpHeaders.AUTHORIZATION, token);
        headers.add("X-CE-Tenant-Id", tenant);
        return http.exchange("/api/v1/orders/by-order-no/{number}", HttpMethod.GET,
                new HttpEntity<>(headers), Map.class, number);
    }

    private OrderServiceGrpc.OrderServiceBlockingStub client(ManagedChannel channel, String token, String tenant) {
        var metadata = new Metadata();
        if (token != null) metadata.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), token);
        metadata.put(Metadata.Key.of("x-ce-tenant-id", Metadata.ASCII_STRING_MARSHALLER), tenant);
        return OrderServiceGrpc.newBlockingStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata)).withDeadlineAfter(10, TimeUnit.SECONDS);
    }

    @Test
    void sameOriginalNumberAcrossHttpAndTlsGrpcWithNoIdentityCarryover() throws Exception {
        var owner = token("René");
        var other = token("Rene");
        create(owner);
        var credentials = TlsChannelCredentials.newBuilder().trustManager(certificate).build();
        var channel = Grpc.newChannelBuilderForAddress("localhost", grpc.getPort(), credentials).build();
        try {
            var request = GetOrderRequest.newBuilder().setOrderId(NUMBER).build();
            for (var identity : Arrays.asList(owner, other, null, owner)) {
                var httpResult = get(identity, "Tenant-A", NUMBER);
                var stub = client(channel, identity, "Tenant-A");
                if (owner.equals(identity)) {
                    assertThat(httpResult.getStatusCode()).isEqualTo(HttpStatus.OK);
                    assertThat(httpResult.getHeaders().getCacheControl()).contains("no-store");
                    assertThat(httpResult.getBody().get("data")).isEqualTo(
                            Map.of("orderNo", NUMBER, "status", "DRAFT", "channel", "WEB"));
                    var response = stub.getOrder(request);
                    assertThat(response.getOrderNumber()).isEqualTo(NUMBER);
                    assertThat(response.getOrderId()).isEqualTo(NUMBER);
                    assertThat(response.getStatus()).isEqualTo("DRAFT");
                    assertThat(response.getCustomerId()).isEmpty();
                } else {
                    assertThat(httpResult.getStatusCode()).isEqualTo(identity == null ? HttpStatus.UNAUTHORIZED : HttpStatus.NOT_FOUND);
                    assertThat(httpResult.getBody().toString()).doesNotContain(NUMBER);
                    assertThatExceptionOfType(StatusRuntimeException.class).isThrownBy(() -> stub.getOrder(request))
                            .satisfies(e -> assertThat(e.getStatus().getCode()).isEqualTo(
                                    identity == null ? Status.Code.UNAUTHENTICATED : Status.Code.NOT_FOUND));
                }
            }
            assertThat(get(owner, "tenant-a", NUMBER).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(get(owner, "Tenant-A", "testorder-01").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(get(token("no-grant"), "Tenant-A", NUMBER).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
            assertThatExceptionOfType(StatusRuntimeException.class)
                    .isThrownBy(() -> client(channel, owner, "tenant-a").getOrder(request))
                    .satisfies(e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED));
            assertThatExceptionOfType(StatusRuntimeException.class)
                    .isThrownBy(() -> client(channel, owner, "Tenant-A").getOrder(request.toBuilder().setOrderId("testorder-01").build()))
                    .satisfies(e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND));
            jdbc.update("UPDATE orders SET is_deleted=1 WHERE order_no=?", NUMBER);
            assertThat(get(owner, "Tenant-A", NUMBER).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        } finally {
            channel.shutdownNow().awaitTermination(10, TimeUnit.SECONDS);
        }
    }
}
