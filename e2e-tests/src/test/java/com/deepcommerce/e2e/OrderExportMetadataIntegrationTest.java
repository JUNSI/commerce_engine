package com.deepcommerce.e2e;

import com.deepcommerce.apps.commerce.CommerceRuntimeApplication;
import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.ownership.OrderExportArtifacts;
import com.deepcommerce.apps.management.ManagementRuntimeApplication;
import com.deepcommerce.apps.management.reporting.CommerceExportServiceCredentials;
import com.deepcommerce.apps.management.reporting.CommerceExportDownloadCredentials;
import com.deepcommerce.apps.management.reporting.ManagementOrderExportDownload;
import com.deepcommerce.apps.management.reporting.ManagementOrderExportMetadata;
import com.deepcommerce.apps.management.reporting.OrderExportReadAssignments;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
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
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.Writer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class OrderExportMetadataIntegrationTest {
    private static final String ISSUER = "https://commerce-service.fixture.invalid";
    private static final TransactionScope A = scope("tenant-a", "shared-maison");
    private static final TransactionScope B = scope("tenant-b", "shared-maison");
    private static final TransactionScope OTHER_MAISON = scope("tenant-a", "other-maison");
    private static final String OPERATOR_A = "Bearer operator-a-fixture";
    private static final String OPERATOR_B = "Bearer operator-b-fixture";
    private static final String GROUP = "Bearer group-fixture";
    private static final String CONFIG_ONLY = "Bearer config-fixture";
    private static final String VIEW_ONLY = "Bearer metadata-only-fixture";

    @Container
    static final MySQLContainer<?> commerceDb = new MySQLContainer<>("mysql:8.0").withDatabaseName("commerce_export");
    @Container
    static final MySQLContainer<?> managementDb = new MySQLContainer<>("mysql:8.0").withDatabaseName("management_export");
    @Container
    static final RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:3.12-alpine");

    @Test
    void managementReadsOnlyAssignedExportsAcrossActualRuntimeBoundaries(@TempDir Path spool) throws Exception {
        var key = new RSAKeyGenerator(2048).keyID("export-fixture-key").generate();
        String bearerA = sign(key, "export-a");
        String bearerB = sign(key, "export-b");
        String downloadA = sign(key, "export-download-a");
        String downloadB = sign(key, "export-download-b");
        var snapshots = new AtomicReference<>(Optional.of(new OrderExportReadAssignments.Snapshot(Set.of(
                new OrderExportReadAssignments.Grant("operator-a", A),
                new OrderExportReadAssignments.Grant("operator-b", B),
                new OrderExportReadAssignments.Grant("config", A),
                new OrderExportReadAssignments.Grant("report-view", A)))));
        var credentialCalls = new AtomicInteger();
        var credentials = new AtomicReference<CommerceExportServiceCredentials>(
                scope -> Optional.of(A.equals(scope) ? bearerA : bearerB));
        var downloadCredentialCalls = new AtomicInteger();
        var downloadCredentials = new AtomicReference<CommerceExportDownloadCredentials>(
                scope -> Optional.of(A.equals(scope) ? downloadA : downloadB));
        var truncate = new AtomicBoolean(false);
        HttpServer verifier = startAdminVerifier();
        try (var commerce = startCommerce(key, spool, truncate)) {
            int commercePort = ((ServletWebServerApplicationContext) commerce).getWebServer().getPort();
            var jdbc = commerce.getBean(JdbcTemplate.class);
            seedJob(jdbc, 11, A, 8);
            seedJob(jdbc, 21, B, 21);
            seedJob(jdbc, 31, OTHER_MAISON, 31);
            String csvA = "Order,Amount\n" + "fixture-a,12.34\n".repeat(7000);
            String csvB = "Order,Amount\nfixture-b,56.78\n";
            seedArtifact(jdbc, spool, 11, csvA);
            seedArtifact(jdbc, spool, 21, csvB);
            var application = new SpringApplication(ManagementRuntimeApplication.class);
            application.addInitializers(context -> {
                context.getBeanFactory().registerSingleton("orderExportAssignments",
                        (OrderExportReadAssignments) snapshots::get);
                context.getBeanFactory().registerSingleton("orderExportCredentials", (CommerceExportServiceCredentials) scope -> {
                    credentialCalls.incrementAndGet();
                    return credentials.get().authorization(scope);
                });
                context.getBeanFactory().registerSingleton("orderExportDownloadCredentials", (CommerceExportDownloadCredentials) scope -> {
                    downloadCredentialCalls.incrementAndGet();
                    return downloadCredentials.get().authorization(scope);
                });
            });
            try (var management = application.run(arguments(managementDb, "--spring.config.name=management-runtime",
                    "--spring.profiles.active=test",
                    "--ce.identity.admin-verifier-url=http://127.0.0.1:" + verifier.getAddress().getPort() + "/verify",
                    "--ce.order-export.commerce-origin=http://127.0.0.1:" + commercePort))) {
                var jobs = management.getBean(ManagementOrderExportMetadata.class);
                assertThat(management.getBean(JdbcTemplate.class)
                        .queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("management");
                assertThat(jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("commerce");
                var page = jobs.list(OPERATOR_A, A, 0, 1);
                assertThat(page.data()).containsExactly(new ManagementOrderExportMetadata.Job(11, "COMPLETED", 8));
                assertThat(page.totalElements()).isEqualTo(1);
                assertThat(page.totalPages()).isEqualTo(1);
                assertThat(jobs.list(OPERATOR_A, A, 1, 1).data()).isEmpty();
                assertThat(jobs.detail(OPERATOR_B, B, 21).rowCount()).isEqualTo(21);
                expect(DcErrorCode.NOT_FOUND, () -> jobs.detail(OPERATOR_A, A, 21));
                expect(DcErrorCode.NOT_FOUND, () -> jobs.detail(OPERATOR_A, A, 31));
                assertThat(jobs.detail(VIEW_ONLY, A, 11).rowCount()).isEqualTo(8);
                var files = management.getBean(ManagementOrderExportDownload.class);
                assertThatThrownBy(() -> files.stream(VIEW_ONLY, A, 11, bytes -> {
                    throw new AssertionError("Metadata permission must not open a destination");
                })).isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThatThrownBy(() -> files.stream(OPERATOR_A, B, 21, bytes -> {
                    throw new AssertionError("Unassigned export must not open a destination");
                })).isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThat(downloadCredentialCalls.get()).isZero();
                assertThatThrownBy(() -> files.stream(OPERATOR_A, A, 21, bytes -> {
                    throw new AssertionError("Missing scoped job must not open a destination");
                })).isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
                downloadCredentials.set(scope -> Optional.of(bearerA));
                assertThatThrownBy(() -> files.stream(OPERATOR_A, A, 11, bytes -> {
                    throw new AssertionError("Metadata service credential must not open a destination");
                })).isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.isRetryable()).isTrue());
                downloadCredentials.set(scope -> Optional.of(A.equals(scope) ? downloadA : downloadB));
                var receivedA = new ByteArrayOutputStream();
                files.stream(OPERATOR_A, A, 11, bytes -> {
                    assertThat(bytes).isEqualTo(csvA.getBytes(StandardCharsets.UTF_8).length);
                    return receivedA;
                });
                assertThat(receivedA.toString(StandardCharsets.UTF_8)).isEqualTo(csvA);
                var receivedB = new ByteArrayOutputStream();
                files.stream(OPERATOR_B, B, 21, bytes -> receivedB);
                assertThat(receivedB.toString(StandardCharsets.UTF_8)).isEqualTo(csvB);
                truncate.set(true);
                var truncated = new ByteArrayOutputStream();
                assertThatThrownBy(() -> files.stream(OPERATOR_A, A, 11, bytes -> truncated))
                        .isInstanceOf(IOException.class);
                assertThat(truncated.size()).isPositive().isLessThan(csvA.getBytes(StandardCharsets.UTF_8).length + 4096);
                truncate.set(false);

                int delegated = credentialCalls.get();
                expect(DcErrorCode.FORBIDDEN, () -> jobs.list(OPERATOR_A, B, 0, 1));
                expect(DcErrorCode.FORBIDDEN, () -> jobs.list(OPERATOR_A, OTHER_MAISON, 0, 1));
                expect(DcErrorCode.FORBIDDEN, () -> jobs.list(GROUP, A, 0, 1));
                expect(DcErrorCode.FORBIDDEN, () -> jobs.list(CONFIG_ONLY, A, 0, 1));
                expect(DcErrorCode.FORBIDDEN, () -> jobs.list(OPERATOR_A, null, 0, 1));
                expect(DcErrorCode.INVALID_REQUEST, () -> jobs.list(OPERATOR_A, A, 0, 201));
                assertThatThrownBy(() -> jobs.list(null, A, 0, 1)).isInstanceOf(ResponseStatusException.class);
                snapshots.set(Optional.empty());
                expectUnavailable(() -> jobs.list(OPERATOR_A, A, 0, 1));
                assertThat(credentialCalls.get()).isEqualTo(delegated);
                snapshots.set(Optional.of(new OrderExportReadAssignments.Snapshot(Set.of(
                        new OrderExportReadAssignments.Grant("operator-a", A),
                        new OrderExportReadAssignments.Grant("operator-a", OTHER_MAISON)))));
                // Commerce independently denies further scopes, even if assigned at Management.
                expectUnavailable(() -> jobs.list(OPERATOR_A, OTHER_MAISON, 0, 1));
                credentials.set(scope -> Optional.empty());
                expectUnavailable(() -> jobs.list(OPERATOR_A, A, 0, 1));
                credentials.set(scope -> Optional.of(bearerB));
                expectUnavailable(() -> jobs.list(OPERATOR_A, A, 0, 1));
                credentials.set(scope -> Optional.of(bearerA));
                commerce.close();
                expectUnavailable(() -> jobs.detail(OPERATOR_A, A, 11));
            }
        } finally {
            verifier.stop(0);
        }
    }

    private static ServletWebServerApplicationContext startCommerce(RSAKey key, Path spool, AtomicBoolean truncate) {
        var application = new SpringApplication(CommerceRuntimeApplication.class);
        application.addInitializers(context -> {
            var keys = new JWKSet(key.toPublicJWK());
            var snapshot = new CommerceIdentitySource.Snapshot(List.of(
                    new CommerceIdentitySource.Binding(A.tenantId(), Kind.SERVICE, ISSUER, "export-a", keys),
                    new CommerceIdentitySource.Binding(B.tenantId(), Kind.SERVICE, ISSUER, "export-b", keys),
                    new CommerceIdentitySource.Binding(A.tenantId(), Kind.SERVICE, ISSUER, "export-download-a", keys),
                    new CommerceIdentitySource.Binding(B.tenantId(), Kind.SERVICE, ISSUER, "export-download-b", keys)));
            context.getBeanFactory().registerSingleton("serviceIdentityFixture", new CommerceIdentitySource() {
                @Override public Optional<Snapshot> activeSnapshot() { return Optional.of(snapshot); }
                @Override public TokenStatus status(Binding binding, String authorization, String subject) { return TokenStatus.ACTIVE; }
            });
            context.getBeanFactory().registerSingleton("artifactFixture", new OrderExportArtifacts() {
                @Override public Writer create(UUID attempt) { throw new AssertionError("Fixture uses sealed files"); }
                @Override public Download open(UUID attempt) throws IOException {
                    Path file = spool.resolve(attempt.toString());
                    return new Download(Files.size(file) + (truncate.get() ? 4096 : 0), Files.newInputStream(file));
                }
                @Override public void discard(UUID attempt) { throw new AssertionError("Fixture files are not mutable"); }
            });
        });
        var settings = new ArrayList<>(List.of("--spring.config.name=commerce-runtime", "--CE_COMMERCE_ROLE=commerce-api",
                "--ce.order-export.metadata.enabled=true", "--ce.order-export.download.enabled=true"));
        settings.addAll(grant("metadata", 0, A, "export-a"));
        settings.addAll(grant("metadata", 1, B, "export-b"));
        settings.addAll(grant("download", 0, A, "export-download-a"));
        settings.addAll(grant("download", 1, B, "export-download-b"));
        return (ServletWebServerApplicationContext) application.run(arguments(commerceDb, settings.toArray(String[]::new)));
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

    private static List<String> grant(String capability, int index, TransactionScope scope, String audience) {
        String key = "--ce.order-export." + capability + ".grants[" + index + "].";
        return List.of(key + "issuer=" + ISSUER, key + "subject=management-fixture", key + "audience=" + audience,
                key + "tenant=" + scope.tenantId().value(), key + "maison=" + scope.maisonId().value(),
                key + "market=" + scope.marketId().value(), key + "seller=" + scope.sellingLegalEntityId().value());
    }

    private static String sign(RSAKey key, String audience) throws Exception {
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(ISSUER).audience(audience).subject("management-fixture")
                        .expirationTime(Date.from(Instant.now().plusSeconds(180))).jwtID(UUID.randomUUID().toString()).build());
        jwt.sign(new RSASSASigner(key));
        return "Bearer " + jwt.serialize();
    }

    private static HttpServer startAdminVerifier() throws Exception {
        var verifier = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        verifier.createContext("/verify", exchange -> {
            String[] identity = switch (String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"))) {
                case OPERATOR_A -> new String[]{"operator-a", "fin"};
                case OPERATOR_B -> new String[]{"operator-b", "fin"};
                case GROUP -> new String[]{"group", "sys_admin"};
                case CONFIG_ONLY -> new String[]{"config", "integrator"};
                case VIEW_ONLY -> new String[]{"report-view", "fraud_analyst"};
                default -> null;
            };
            String body = identity == null ? "{\"active\":false,\"error\":\"INVALID_SIGNATURE\"}"
                    : "{\"active\":true,\"sub\":\"%s\",\"roles\":[\"%s\"],\"store_scope\":[],\"channel_scope\":[],\"brand_scope\":[]}"
                            .formatted(identity[0], identity[1]);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.sendResponseHeaders(identity == null ? 401 : 200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        verifier.start();
        return verifier;
    }

    private static TransactionScope scope(String tenant, String maison) {
        return new TransactionScope(new TenantId(tenant), new MaisonId(maison), new MarketId("cn"),
                new SellingLegalEntityId("shared-seller"));
    }

    private static void seedJob(JdbcTemplate jdbc, long id, TransactionScope scope, int rows) {
        jdbc.update("""
                INSERT INTO `import-exports`(id, job_no, job_name, job_type, entity_type, status, file_format,
                    success_records, failed_records, total_records)
                VALUES (?, ?, 'Synthetic export', 'EXPORT', 'orders', 'COMPLETED', 'csv', ?, 0, ?)
                """, id, "fixture-export-" + id, rows, rows);
        jdbc.update("""
                INSERT INTO order_csv_export_scope(job_id,tenant_id,maison_id,market_id,selling_legal_entity_id,filters)
                VALUES (?,?,?,?,?,'{}')
                """, id, scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(), scope.sellingLegalEntityId().value());
    }

    private static void seedArtifact(JdbcTemplate jdbc, Path spool, long id, String csv) throws IOException {
        UUID token = UUID.randomUUID();
        Files.writeString(spool.resolve(token.toString()), csv);
        jdbc.update("UPDATE order_csv_export_scope SET artifact_token=? WHERE job_id=?", token.toString(), id);
    }

    private static void expect(DcErrorCode code, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.getErrorCode()).isEqualTo(code));
    }

    private static void expectUnavailable(Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(DcException.class, failure -> {
            assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
            assertThat(failure.isRetryable()).isTrue();
        });
    }
}
