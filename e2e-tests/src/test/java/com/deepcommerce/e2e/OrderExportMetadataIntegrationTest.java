package com.deepcommerce.e2e;

import com.deepcommerce.apps.commerce.CommerceRuntimeApplication;
import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.ownership.OrderExportArtifacts;
import com.deepcommerce.apps.management.ManagementRuntimeApplication;
import com.deepcommerce.apps.management.reporting.CommerceExportSubmitCredentials;
import com.deepcommerce.apps.management.reporting.ManagementOrderExportDownload;
import com.deepcommerce.apps.management.reporting.ManagementOrderExportMetadata;
import com.deepcommerce.apps.management.reporting.OrderExportReadAssignments;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.jwt.AdminActiveScope;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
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
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.Writer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private static final String OPERATOR_A_B = "Bearer operator-a-second-session-fixture";
    private static final String NO_ACTIVE_SCOPE = "Bearer no-active-scope-fixture";
    private static final String MALFORMED_ACTIVE_SCOPE = "Bearer malformed-active-scope-fixture";
    private static final String OPERATOR_B = "Bearer operator-b-fixture";
    private static final String OPERATOR_PEER = "Bearer operator-peer-fixture";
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
        String submitA = sign(key, "export-submit-a", "operator-a", A);
        String submitPeer = sign(key, "export-submit-a", "operator-peer", A);
        String submitWrongScope = sign(key, "export-submit-a", "operator-a", OTHER_MAISON);
        String submitWithoutOperator = sign(key, "export-submit-a");
        String metadataAudienceWithOperator = sign(key, "export-a", "operator-a", A);
        var snapshots = new AtomicReference<>(Optional.of(new OrderExportReadAssignments.Snapshot(Set.of(
                new OrderExportReadAssignments.Grant("operator-a", A),
                new OrderExportReadAssignments.Grant("operator-peer", A),
                new OrderExportReadAssignments.Grant("operator-b", B),
                new OrderExportReadAssignments.Grant("config", A),
                new OrderExportReadAssignments.Grant("report-view", A)))));
        var initialAssignments = snapshots.get();
        var credentialCalls = new AtomicInteger();
        var downloadCredentialCalls = new AtomicInteger();
        var submitCredentialCalls = new AtomicInteger();
        var submitOverride = new AtomicReference<String>();
        Path mounted = Files.createDirectory(spool.resolve("credentials"));
        Path metadataAFile = writeToken(mounted.resolve("metadata-a.jwt"), bearerA);
        Path metadataBFile = writeToken(mounted.resolve("metadata-b.jwt"), bearerB);
        Path downloadAFile = writeToken(mounted.resolve("download-a.jwt"), downloadA);
        Path downloadBFile = writeToken(mounted.resolve("download-b.jwt"), downloadB);
        var truncate = new AtomicBoolean(false);
        HttpServer verifier = startAdminVerifier();
        try (var commerce = startCommerce(key, spool, truncate, credentialCalls, downloadCredentialCalls)) {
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
                context.getBeanFactory().registerSingleton("orderExportSubmitCredentials", (CommerceExportSubmitCredentials) (operator, scope) -> {
                    submitCredentialCalls.incrementAndGet();
                    if (!A.equals(scope)) {
                        return Optional.empty();
                    }
                    return Optional.ofNullable(submitOverride.get() == null
                            ? "operator-peer".equals(operator) ? submitPeer : submitA : submitOverride.get());
                });
            });
            var settings = new ArrayList<>(List.of("--spring.config.name=management-runtime",
                    "--spring.profiles.active=test",
                    "--ce.order-export.public-download.enabled=true",
                    "--ce.order-export.public-submit.enabled=true",
                    "--ce.order-export.public-metadata.enabled=true",
                    "--ce.management.commerce-credentials.export-metadata.enabled=true",
                    "--ce.management.commerce-credentials.export-download.enabled=true",
                    "--ce.order-export.public-metadata.complete-export-scopes[0].tenant=" + A.tenantId().value(),
                    "--ce.order-export.public-metadata.complete-export-scopes[0].maison=" + A.maisonId().value(),
                    "--ce.order-export.public-metadata.complete-export-scopes[0].market=" + A.marketId().value(),
                    "--ce.order-export.public-metadata.complete-export-scopes[0].seller=" + A.sellingLegalEntityId().value(),
                    "--ce.identity.admin-verifier-url=http://127.0.0.1:" + verifier.getAddress().getPort() + "/verify",
                    "--ce.order-export.commerce-origin=http://127.0.0.1:" + commercePort));
            settings.addAll(credentialBinding("metadata", 0, A, metadataAFile));
            settings.addAll(credentialBinding("metadata", 1, B, metadataBFile));
            settings.addAll(credentialBinding("metadata", 2, OTHER_MAISON, metadataAFile));
            settings.addAll(credentialBinding("download", 0, A, downloadAFile));
            settings.addAll(credentialBinding("download", 1, B, downloadBFile));
            try (var management = application.run(arguments(managementDb, settings.toArray(String[]::new)))) {
                var jobs = management.getBean(ManagementOrderExportMetadata.class);
                assertThat(management.getBean(JdbcTemplate.class)
                        .queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("management");
                assertThat(jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("commerce");
                var page = jobs.list(OPERATOR_A, A, 0, 1);
                assertThat(page.data()).containsExactly(new ManagementOrderExportMetadata.Job(11, "COMPLETED", 8, jobNumber(11), true));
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
                writeToken(downloadAFile, bearerA);
                assertThatThrownBy(() -> files.stream(OPERATOR_A, A, 11, bytes -> {
                    throw new AssertionError("Metadata service credential must not open a destination");
                })).isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.isRetryable()).isTrue());
                writeToken(downloadAFile, downloadA);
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

                assertThat(jobs.list(OPERATOR_A, 0, 5).data()).containsExactly(new ManagementOrderExportMetadata.Job(11, "COMPLETED", 8, jobNumber(11), true));
                assertThat(jobs.detail(OPERATOR_B, 21).rowCount()).isEqualTo(21);
                int beforeSelectionDenials = credentialCalls.get();
                expect(DcErrorCode.FORBIDDEN, () -> jobs.list(NO_ACTIVE_SCOPE, 0, 5));
                expect(DcErrorCode.FORBIDDEN, () -> jobs.list(MALFORMED_ACTIVE_SCOPE, 0, 5));
                expect(DcErrorCode.FORBIDDEN, () -> jobs.list(OPERATOR_A_B, 0, 5));
                expect(DcErrorCode.FORBIDDEN, () -> jobs.list(GROUP, 0, 5));
                assertThat(credentialCalls.get()).isEqualTo(beforeSelectionDenials);
                snapshots.set(Optional.of(new OrderExportReadAssignments.Snapshot(Set.of(
                        new OrderExportReadAssignments.Grant("operator-a", A),
                        new OrderExportReadAssignments.Grant("operator-a", B)))));
                assertThat(jobs.list(OPERATOR_A_B, 0, 5).data()).containsExactly(new ManagementOrderExportMetadata.Job(21, "COMPLETED", 21, jobNumber(21), true));
                assertThat(jobs.detail(OPERATOR_A, 11).rowCount()).isEqualTo(8);
                expect(DcErrorCode.NOT_FOUND, () -> jobs.detail(OPERATOR_A_B, 11));
                var secondSessionFile = new ByteArrayOutputStream();
                files.stream(OPERATOR_A_B, 21, bytes -> secondSessionFile);
                assertThat(secondSessionFile.toString(StandardCharsets.UTF_8)).isEqualTo(csvB);
                snapshots.set(initialAssignments);
                int beforeRevokedDownload = downloadCredentialCalls.get();
                assertThatThrownBy(() -> files.stream(OPERATOR_A_B, 21, bytes -> {
                    throw new AssertionError("Revoked session scope must not open a destination");
                })).isInstanceOfSatisfying(DcException.class, failure -> assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
                assertThat(downloadCredentialCalls.get()).isEqualTo(beforeRevokedDownload);

                int port = ((ServletWebServerApplicationContext) management).getWebServer().getPort();
                var browser = HttpClient.newHttpClient();
                String orderA = "order-csv-" + page.data().get(0).jobNumber();
                String orderB = "order-csv-" + jobNumber(21);
                var publicFile = download(browser, port, "GET", orderA, OPERATOR_A);
                assertThat(publicFile.statusCode()).isEqualTo(200);
                assertThat(publicFile.body()).isEqualTo(csvA);
                assertThat(publicFile.headers().firstValue("Content-Disposition")).contains("attachment; filename=\"orders.csv\"");
                assertThat(publicFile.headers().firstValue("Cache-Control")).contains("no-store");
                assertThat(publicFile.headers().firstValue("Content-Type")).contains("application/octet-stream");
                assertThat(publicFile.headers().firstValue("X-CE-Order-Export-Download")).isEmpty();
                var head = download(browser, port, "HEAD", orderA, OPERATOR_A);
                assertThat(head.statusCode()).isEqualTo(200);
                assertThat(head.body()).isEmpty();
                assertThat(head.headers().firstValueAsLong("Content-Length")).hasValue(csvA.getBytes(StandardCharsets.UTF_8).length);
                var publicB = download(browser, port, "GET", orderB, OPERATOR_B);
                assertThat(publicB.statusCode()).isEqualTo(200);
                assertThat(publicB.body()).isEqualTo(csvB);
                assertThat(download(browser, port, "GET", orderB, OPERATOR_A).statusCode()).isEqualTo(404);
                assertThat(download(browser, port, "GET", "order-csv-" + jobNumber(31), OPERATOR_A).statusCode()).isEqualTo(404);
                seedJob(jdbc, 41, A, 0);
                jdbc.update("UPDATE `import-exports` SET status='PENDING' WHERE id=41");
                assertThat(download(browser, port, "GET", "order-csv-" + jobNumber(41), OPERATOR_A).statusCode()).isEqualTo(409);
                verifyTaskQueries(jdbc, browser, port, orderA, orderB, credentialCalls);
                int beforePublicDenials = downloadCredentialCalls.get();
                assertThat(download(browser, port, "GET", orderA, VIEW_ONLY).statusCode()).isEqualTo(403);
                assertThat(download(browser, port, "GET", orderA, NO_ACTIVE_SCOPE).statusCode()).isEqualTo(403);
                assertThat(download(browser, port, "GET", orderA, null).statusCode()).isEqualTo(401);
                assertThat(download(browser, port, "GET", "11", OPERATOR_A).statusCode()).isEqualTo(404);
                assertThat(download(browser, port, "GET", "order-csv-" + jobNumber(11).toUpperCase(java.util.Locale.ROOT), OPERATOR_A)
                        .statusCode()).isEqualTo(404);
                assertThat(downloadCredentialCalls.get()).isEqualTo(beforePublicDenials);
                truncate.set(true);
                var interrupted = browser.send(downloadRequest(port, "GET", orderA, OPERATOR_A), HttpResponse.BodyHandlers.ofInputStream());
                assertThat(interrupted.statusCode()).isEqualTo(200);
                try (var in = interrupted.body()) {
                    assertThat(new String(in.readNBytes(64), StandardCharsets.UTF_8)).startsWith("Order,Amount\nfixture-a,");
                    assertThatThrownBy(in::readAllBytes).isInstanceOf(IOException.class);
                }
                truncate.set(false);

                verifySubmission(jdbc, browser, port, submitCredentialCalls, submitOverride,
                        List.of(bearerA, downloadA, submitPeer, submitWithoutOperator, submitWrongScope, metadataAudienceWithOperator));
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
                Files.delete(metadataAFile);
                expectUnavailable(() -> jobs.list(OPERATOR_A, A, 0, 1));
                writeToken(metadataAFile, bearerB);
                expectUnavailable(() -> jobs.list(OPERATOR_A, A, 0, 1));
                writeToken(metadataAFile, bearerA);
                assertThat(jobs.detail(OPERATOR_A, A, 11).rowCount()).isEqualTo(8);
                commerce.close();
                expectUnavailable(() -> jobs.detail(OPERATOR_A, A, 11));
            }
        } finally {
            verifier.stop(0);
        }
    }

    private static ServletWebServerApplicationContext startCommerce(RSAKey key, Path spool, AtomicBoolean truncate,
            AtomicInteger metadataRequests, AtomicInteger downloadRequests) {
        var application = new SpringApplication(CommerceRuntimeApplication.class);
        application.addInitializers(context -> {
            var keys = new JWKSet(key.toPublicJWK());
            var snapshot = new CommerceIdentitySource.Snapshot(List.of(
                    new CommerceIdentitySource.Binding(A.tenantId(), Kind.SERVICE, ISSUER, "export-a", keys),
                    new CommerceIdentitySource.Binding(B.tenantId(), Kind.SERVICE, ISSUER, "export-b", keys),
                    new CommerceIdentitySource.Binding(A.tenantId(), Kind.SERVICE, ISSUER, "export-download-a", keys),
                    new CommerceIdentitySource.Binding(B.tenantId(), Kind.SERVICE, ISSUER, "export-download-b", keys),
                    new CommerceIdentitySource.Binding(A.tenantId(), Kind.SERVICE, ISSUER, "export-submit-a", keys)));
            context.getBeanFactory().registerSingleton("serviceIdentityFixture", new CommerceIdentitySource() {
                @Override public Optional<Snapshot> activeSnapshot() { return Optional.of(snapshot); }
                @Override public TokenStatus status(Binding binding, String authorization, String subject) {
                    switch (binding.audience()) {
                        case "export-a", "export-b" -> metadataRequests.incrementAndGet();
                        case "export-download-a", "export-download-b" -> downloadRequests.incrementAndGet();
                        default -> { }
                    }
                    return TokenStatus.ACTIVE;
                }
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
                "--ce.order-export.metadata.enabled=true", "--ce.order-export.download.enabled=true", "--ce.order-export.submit.enabled=true"));
        settings.addAll(grant("metadata", 0, A, "export-a"));
        settings.addAll(grant("metadata", 1, B, "export-b"));
        settings.addAll(grant("download", 0, A, "export-download-a"));
        settings.addAll(grant("download", 1, B, "export-download-b"));
        settings.addAll(grant("submit", 0, A, "export-submit-a"));
        return (ServletWebServerApplicationContext) application.run(arguments(commerceDb, settings.toArray(String[]::new)));
    }

    private static Path writeToken(Path file, String bearer) throws IOException {
        return Files.writeString(file, bearer.substring("Bearer ".length()));
    }

    private static List<String> credentialBinding(String capability, int index, TransactionScope scope, Path file) {
        String prefix = "--ce.management.commerce-credentials.export-" + capability + ".bindings[" + index + "].";
        return List.of(prefix + "tenant=" + scope.tenantId().value(), prefix + "maison=" + scope.maisonId().value(),
                prefix + "market=" + scope.marketId().value(), prefix + "seller=" + scope.sellingLegalEntityId().value(),
                prefix + "token-file=" + file);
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
        return sign(key, audience, null, null);
    }

    private static String sign(RSAKey key, String audience, String operator, TransactionScope scope) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).audience(audience).subject("management-fixture")
                .expirationTime(Date.from(Instant.now().plusSeconds(180))).jwtID(UUID.randomUUID().toString());
        if (operator != null) {
            claims.claim("export_operator", operator).claim("export_scope", AdminActiveScope.encode(scope));
        }
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                claims.build());
        jwt.sign(new RSASSASigner(key));
        return "Bearer " + jwt.serialize();
    }

    private static HttpServer startAdminVerifier() throws Exception {
        var verifier = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var mapper = new ObjectMapper();
        verifier.createContext("/verify", exchange -> {
            String token = String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"));
            String[] identity = switch (token) {
                case OPERATOR_A, OPERATOR_A_B, NO_ACTIVE_SCOPE, MALFORMED_ACTIVE_SCOPE -> new String[]{"operator-a", "fin"};
                case OPERATOR_B -> new String[]{"operator-b", "fin"};
                case OPERATOR_PEER -> new String[]{"operator-peer", "fin"};
                case GROUP -> new String[]{"group", "sys_admin"};
                case CONFIG_ONLY -> new String[]{"config", "integrator"};
                case VIEW_ONLY -> new String[]{"report-view", "fraud_analyst"};
                default -> null;
            };
            Map<String, Object> body = new HashMap<>();
            if (identity == null) {
                body.putAll(Map.of("active", false, "error", "INVALID_SIGNATURE"));
            } else {
                body.putAll(Map.of("active", true, "sub", identity[0], "roles", List.of(identity[1]),
                        "store_scope", List.of(), "channel_scope", List.of(), "brand_scope", List.of()));
                if (!NO_ACTIVE_SCOPE.equals(token)) {
                    Object selection = switch (token) {
                        case OPERATOR_B, OPERATOR_A_B -> AdminActiveScope.encode(B);
                        case MALFORMED_ACTIVE_SCOPE -> Map.of("tenant", A.tenantId().value());
                        default -> AdminActiveScope.encode(A);
                    };
                    body.put(AdminActiveScope.VERIFIED_FIELD, selection);
                }
            }
            byte[] bytes = mapper.writeValueAsBytes(body);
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
                """, id, jobNumber(id), rows, rows);
        jdbc.update("""
                INSERT INTO order_csv_export_scope(job_id,tenant_id,maison_id,market_id,selling_legal_entity_id,filters)
                VALUES (?,?,?,?,?,'{}')
                """, id, scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(), scope.sellingLegalEntityId().value());
    }

    private static String jobNumber(long id) {
        return "%032x".formatted(id);
    }

    private static void verifySubmission(JdbcTemplate jdbc, HttpClient client, int port, AtomicInteger credentialCalls,
            AtomicReference<String> override, List<String> invalidCredentials) throws Exception {
        String key = "019b31ee-c000-7000-8000-000000000001";
        String body = "{\"entityType\":\"orders\",\"filter\":{\"customerId\":12},\"columns\":[\"totalAmount\",\"orderNumber\"]}";
        var mapper = new ObjectMapper();
        var handler = HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8);
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM order_csv_export_scope", Long.class);
        var first = client.sendAsync(submitRequest(port, OPERATOR_A, key, body), handler);
        var retry = client.sendAsync(submitRequest(port, OPERATOR_A, key, body), handler);
        var original = first.get(15, java.util.concurrent.TimeUnit.SECONDS);
        var replay = retry.get(15, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(original.statusCode()).isEqualTo(200);
        assertThat(replay.statusCode()).isEqualTo(200);
        var job = mapper.readTree(original.body()).path("data");
        assertThat(job.path("jobId").asText()).matches("order-csv-[0-9a-f]{32}");
        assertThat(job.has("fileUrl")).isFalse();
        assertThat(mapper.readTree(replay.body()).path("data")).isEqualTo(job);
        assertThat(original.headers().firstValue("Cache-Control")).contains("no-store");
        var peer = client.send(submitRequest(port, OPERATOR_PEER, key, body), handler);
        assertThat(peer.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(peer.body()).path("data").path("jobId").asText()).isNotEqualTo(job.path("jobId").asText());
        assertThat(client.send(submitRequest(port, OPERATOR_A, key, body.replace("customerId\":12", "customerId\":13")), handler).statusCode()).isEqualTo(409);
        assertThat(client.send(submitRequest(port, OPERATOR_A, key, body.replace("totalAmount", "currency")), handler).statusCode()).isEqualTo(409);
        assertThat(client.send(submitRequest(port, OPERATOR_A, key, body.replace("orders", "customers")), handler).statusCode()).isEqualTo(422);
        assertThat(client.send(submitRequest(port, OPERATOR_A, key, body.replace("totalAmount", "unknown")), handler).statusCode()).isEqualTo(400);
        int delegated = credentialCalls.get();
        assertThat(client.send(submitRequest(port, VIEW_ONLY, key, body), handler).statusCode()).isEqualTo(403);
        assertThat(client.send(submitRequest(port, NO_ACTIVE_SCOPE, key, body), handler).statusCode()).isEqualTo(403);
        assertThat(client.send(submitRequest(port, OPERATOR_A, null, body), handler).statusCode()).isEqualTo(400);
        assertThat(client.send(submitRequest(port, OPERATOR_A, key, "{\"entityType\":\"orders\",\"entityType\":\"orders\"}"), handler).statusCode()).isEqualTo(400);
        assertThat(credentialCalls.get()).isEqualTo(delegated);
        String unused = "019b31ee-c000-7000-8000-000000000002";
        for (String invalid : invalidCredentials) {
            override.set(invalid);
            assertThat(client.send(submitRequest(port, OPERATOR_A, unused, body), handler).statusCode()).isEqualTo(503);
        }
        override.set(null);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_csv_export_scope", Long.class)).isEqualTo(before + 2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scoped_command_receipt WHERE command_name='ORDER_EXPORT_SUBMIT'", Long.class))
                .isEqualTo(2L);
        String stored = jdbc.queryForObject("""
                SELECT scope.filters FROM order_csv_export_scope scope
                JOIN `import-exports` job ON job.id=scope.job_id WHERE job.job_no=? AND scope.tenant_id=?
                """, String.class, job.path("jobId").asText().substring("order-csv-".length()), A.tenantId().value());
        assertThat(mapper.readTree(stored).path("columns").toString()).isEqualTo("[\"TOTAL_AMOUNT\",\"ORDER_NUMBER\"]");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM order_csv_export_scope scope JOIN `import-exports` job ON job.id=scope.job_id
                WHERE job.status='CSV_PENDING_V2' AND scope.tenant_id=?
                """, Long.class, A.tenantId().value())).isEqualTo(2L);
    }

    private static HttpRequest submitRequest(int port, String token, String key, String body) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/admin/api/v1/exports"))
                .timeout(java.time.Duration.ofSeconds(12)).header("Authorization", token)
                .header("Content-Type", "application/json").header("X-Channel", "ADMIN").header("X-Tenant", B.tenantId().value());
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return request.POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private static void verifyTaskQueries(JdbcTemplate jdbc, HttpClient browser, int port, String orderA, String orderB,
            AtomicInteger credentialCalls) throws Exception {
        var mapper = new ObjectMapper();
        String pending = "order-csv-" + jobNumber(41);
        jdbc.update("UPDATE `import-exports` SET created_at='2021-01-01 00:00:00' WHERE id=41");
        jdbc.update("UPDATE `import-exports` SET created_at='2021-02-01 00:00:00' WHERE id=11");
        var latest = taskQuery(browser, port, "?type=EXPORT&page=0&size=1", VIEW_ONLY, "ADMIN");
        assertThat(latest.statusCode()).isEqualTo(200);
        assertThat(latest.headers().firstValue("Cache-Control")).contains("no-store");
        var page = mapper.readTree(latest.body());
        assertThat(page.path("totalElements").asInt()).isEqualTo(2);
        assertThat(page.path("totalPages").asInt()).isEqualTo(2);
        assertThat(page.path("size").asInt()).isEqualTo(1);
        assertThat(page.path("data").get(0).path("jobId").asText()).isEqualTo(orderA);
        var ascending = taskQuery(browser, port, "?type=EXPORT&page=0&size=1&sort=createdAt,asc", OPERATOR_A, "ADMIN");
        assertThat(ascending.statusCode()).isEqualTo(200);
        var pendingTask = mapper.readTree(ascending.body()).path("data").get(0);
        assertThat(pendingTask.path("jobId").asText()).isEqualTo(pending);
        assertThat(pendingTask.path("status").asText()).isEqualTo("pending");
        assertThat(pendingTask.has("fileUrl")).isFalse();
        var secondPage = taskQuery(browser, port, "?type=EXPORT&page=1&size=1", OPERATOR_A, "ADMIN");
        assertThat(secondPage.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(secondPage.body()).path("data").get(0).path("jobId").asText()).isEqualTo(pending);
        var detail = taskQuery(browser, port, "/" + orderA, VIEW_ONLY, "ADMIN");
        assertThat(detail.statusCode()).isEqualTo(200);
        assertThat(detail.body()).doesNotContain("artifact", "jobNumber", "tenant-a");
        var result = mapper.readTree(detail.body());
        assertThat(result.path("code").asText()).isEqualTo("200");
        assertThat(result.path("timestamp").asLong()).isPositive();
        assertThat(result.path("data").path("totalRecords").asInt()).isEqualTo(8);
        assertThat(result.path("data").path("fileUrl").asText()).isEqualTo("/api/v1/exports/" + orderA + "/download");
        assertThat(taskQuery(browser, port, "/" + orderB, OPERATOR_A, "ADMIN").statusCode()).isEqualTo(404);
        assertThat(taskQuery(browser, port, "/" + orderB, OPERATOR_B, "ADMIN").statusCode()).isEqualTo(200);
        assertThat(taskQuery(browser, port, "/order-csv-" + jobNumber(31), OPERATOR_A, "ADMIN").statusCode()).isEqualTo(404);
        int delegated = credentialCalls.get();
        assertThat(taskQuery(browser, port, "?type=EXPORT", OPERATOR_B, "ADMIN").statusCode()).isEqualTo(503);
        assertThat(taskQuery(browser, port, "?type=IMPORT", OPERATOR_A, "ADMIN").statusCode()).isEqualTo(503);
        assertThat(taskQuery(browser, port, "", OPERATOR_A, "ADMIN").statusCode()).isEqualTo(503);
        assertThat(taskQuery(browser, port, "?type=EXPORT&sort=other,asc", OPERATOR_A, "ADMIN").statusCode()).isEqualTo(400);
        assertThat(taskQuery(browser, port, "?type=EXPORT&size=201", OPERATOR_A, "ADMIN").statusCode()).isEqualTo(400);
        assertThat(taskQuery(browser, port, "/" + orderA, NO_ACTIVE_SCOPE, "ADMIN").statusCode()).isEqualTo(403);
        assertThat(taskQuery(browser, port, "/" + orderA, null, "ADMIN").statusCode()).isEqualTo(401);
        assertThat(taskQuery(browser, port, "/" + orderA, OPERATOR_A, "WEB").statusCode()).isEqualTo(400);
        assertThat(taskQuery(browser, port, "/" + orderA, OPERATOR_A, null).statusCode()).isEqualTo(400);
        assertThat(taskQuery(browser, port, "/11", OPERATOR_A, "ADMIN").statusCode()).isEqualTo(404);
        assertThat(credentialCalls.get()).isEqualTo(delegated);
    }

    private static HttpResponse<String> taskQuery(HttpClient client, int port, String suffix, String bearer, String channel) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/admin/api/v1/imports/exports/tasks" + suffix))
                .GET().timeout(java.time.Duration.ofSeconds(10)).header("X-Tenant", B.tenantId().value());
        if (bearer != null) {
            request.header("Authorization", bearer);
        }
        if (channel != null) {
            request.header("X-Channel", channel);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> download(HttpClient client, int port, String method, String reference, String bearer) throws Exception {
        return client.send(downloadRequest(port, method, reference, bearer), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpRequest downloadRequest(int port, String method, String reference, String bearer) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/exports/" + reference + "/download"))
                .method(method, HttpRequest.BodyPublishers.noBody()).timeout(java.time.Duration.ofSeconds(12));
        request.header("X-Tenant", B.tenantId().value());
        if (bearer != null) {
            request.header("Authorization", bearer);
        }
        return request.build();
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
