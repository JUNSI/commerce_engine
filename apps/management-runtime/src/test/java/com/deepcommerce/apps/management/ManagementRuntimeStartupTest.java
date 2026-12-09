package com.deepcommerce.apps.management;

import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.deepcommerce.adminbff.domain.permission.RoleRepository;
import com.deepcommerce.apps.management.configuration.ConfigurationDraftAssignments;
import com.deepcommerce.apps.management.configuration.ConfigurationDraftAssignments.Grant;
import com.deepcommerce.apps.management.configuration.ManagementConfigurationDrafts;
import com.deepcommerce.configuration.domain.ownership.ConfigurationDraftScope;
import com.deepcommerce.configuration.domain.repository.ConfigEntryRepository;
import com.deepcommerce.platform.jwt.AdminActiveScope;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ClassUtils;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(classes = ManagementRuntimeApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS, properties = "ce.configuration-drafts.http.enabled=true")
@ActiveProfiles("test")
@Import(ManagementRuntimeStartupTest.DraftAssignmentsFixture.class)
class ManagementRuntimeStartupTest extends AbstractIntegrationTest {
    private static final ConfigurationDraftScope OWNER_A =
            new ConfigurationDraftScope(new TenantId("fixture-tenant-a"), new MaisonId("shared-maison"));
    private static final ConfigurationDraftScope OWNER_B =
            new ConfigurationDraftScope(new TenantId("fixture-tenant-b"), OWNER_A.maison());
    private static final ConfigurationDraftScope OTHER_MAISON =
            new ConfigurationDraftScope(OWNER_A.tenant(), new MaisonId("other-maison"));
    private static final String ADMIN_A = "Bearer management-admin-a-fixture";
    private static final String ADMIN_B = "Bearer management-admin-b-fixture";
    private static final String ADMIN_OTHER_MAISON = "Bearer management-admin-other-maison-fixture";
    private static final String NO_ACTIVE_SCOPE = "Bearer management-no-active-scope-fixture";
    private static final String GROUP = "Bearer management-group-fixture";
    private static final String AUDITOR = "Bearer management-auditor-fixture";
    private static final String DRAFTS = "/internal/management/configuration-drafts";
    private static final ConfigurationDraftAssignments.Snapshot APPROVED_GRANTS = new ConfigurationDraftAssignments.Snapshot(
            Set.of(new Grant("editor-a", OWNER_A), new Grant("editor-b", OWNER_B),
                    new Grant("editor-a", OTHER_MAISON), new Grant("auditor-a", OWNER_A)));
    private static final AtomicReference<Optional<ConfigurationDraftAssignments.Snapshot>> GRANTS =
            new AtomicReference<>(Optional.of(APPROVED_GRANTS));
    private static HttpServer verifier;

    @Autowired
    ApplicationContext context;

    @Autowired
    TestRestTemplate http;

    @Autowired
    ObjectMapper mapper;

    @DynamicPropertySource
    static void configureVerifier(DynamicPropertyRegistry registry) {
        try {
            verifier = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            verifier.createContext("/auth/verify", exchange -> {
                record Identity(String subject, String role, ConfigurationDraftScope scope) {}
                Identity identity = switch (String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    case ADMIN_A -> new Identity("editor-a", "sys_admin", OWNER_A);
                    case ADMIN_B -> new Identity("editor-b", "integrator", OWNER_B);
                    case ADMIN_OTHER_MAISON -> new Identity("editor-a", "sys_admin", OTHER_MAISON);
                    case NO_ACTIVE_SCOPE -> new Identity("editor-a", "sys_admin", null);
                    case GROUP -> new Identity("group-admin", "sys_admin", OWNER_A);
                    case AUDITOR -> new Identity("auditor-a", "auditor", OWNER_A);
                    default -> null;
                };
                String body = identity == null ? "{\"active\":false,\"error\":\"INVALID_SIGNATURE\"}"
                        : "{\"active\":true,\"sub\":\"%s\",\"roles\":[\"%s\"],\"store_scope\":[],\"channel_scope\":[],\"brand_scope\":[]}"
                                .formatted(identity.subject(), identity.role());
                var codec = new ObjectMapper();
                var response = (com.fasterxml.jackson.databind.node.ObjectNode) codec.readTree(body);
                if (identity != null && identity.scope() != null) {
                    var scope = new TransactionScope(identity.scope().tenant(), identity.scope().maison(),
                            new MarketId("fixture-market"), new SellingLegalEntityId("fixture-seller"));
                    response.set(AdminActiveScope.VERIFIED_FIELD, codec.valueToTree(AdminActiveScope.encode(scope)));
                }
                byte[] bytes = codec.writeValueAsBytes(response);
                try (exchange) {
                    exchange.sendResponseHeaders(identity == null ? 401 : 200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                }
            });
            verifier.start();
            registry.add("ce.identity.admin-verifier-url", () -> "http://127.0.0.1:" + verifier.getAddress().getPort() + "/auth/verify");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    @AfterAll
    static void stopVerifier() {
        if (verifier != null) {
            verifier.stop(0);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class DraftAssignmentsFixture {
        @Bean
        ConfigurationDraftAssignments configurationDraftAssignments() {
            return GRANTS::get;
        }
    }

    @Test
    void startsWithOwnedGovernanceSchemaAndBroker() {
        assertThat(context.getBean(AuditLogRepository.class).count()).isZero();
        assertThat(context.getBean(RoleRepository.class).count()).isZero();
        assertThat(context.getBean(ConfigEntryRepository.class).count()).isZero();
        assertThat(context.getBean(OutboxEventRepository.class).count()).isZero();
        verifyOutboxDelivery(context, context);
        var jdbc = context.getBean(JdbcTemplate.class);
        assertThat(jdbc.queryForObject("SELECT owner FROM ce_schema_owner", String.class)).isEqualTo("management");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history", Integer.class)).isEqualTo(6);
        assertThat(context.getBean(RabbitAdmin.class).getQueueInfo("dlx.management")).isNotNull();

        var health = http.getForEntity("/actuator/health", String.class);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(health.getBody()).contains("\"status\":\"UP\"");
        assertThat(http.getForEntity("/admin/api/v1/orders", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(http.getForEntity("/api/v1/exports/order-csv-000000000000000000000000000000ab/download", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(http.getForEntity("/admin/api/v1/imports/exports/tasks?type=EXPORT", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(http.postForEntity("/admin/api/v1/exports", Map.of("entityType", "orders"), String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(context.getBeanNamesForType(org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor.class))
                .hasSize(1);
    }

    @Test
    void configurationDraftsRequireBothVerifiedAuthorityAndExactTenantMaisonGrant() {
        var drafts = context.getBean(ManagementConfigurationDrafts.class);
        var jdbc = context.getBean(JdbcTemplate.class);
        var unassignedMaison = new ConfigurationDraftScope(OWNER_A.tenant(), new MaisonId("unassigned-maison"));
        String key = "fixture.shared-draft";
        try {
            var first = drafts.createDraft(ADMIN_A, OWNER_A, key, "draft-a", "notes-a");
            var second = drafts.createDraft(ADMIN_B, OWNER_B, key, "draft-b", null);
            jdbc.update("INSERT INTO config_entries(config_key,config_value,scope) VALUES(?, 'legacy-draft', 'fixture-tenant-a')", key);
            assertThat(drafts.findDraft(ADMIN_A, OWNER_A, key).getId()).isEqualTo(first.getId());
            assertThat(drafts.findDraft(ADMIN_B, OWNER_B, key).getId()).isEqualTo(second.getId());
            assertThat(drafts.pageDrafts(ADMIN_A, OWNER_A, PageRequest.of(0, 1)).getTotalElements()).isEqualTo(1);

            assertThatThrownBy(() -> drafts.findDraft(ADMIN_A, OWNER_B, key))
                    .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
            assertThatThrownBy(() -> drafts.findDraft(ADMIN_A, unassignedMaison, key))
                    .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
            assertThatThrownBy(() -> drafts.findDraft(GROUP, OWNER_A, key))
                    .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
            assertThatThrownBy(() -> drafts.findDraft("Bearer unknown", OWNER_A, key))
                    .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
            assertThat(drafts.findDraft(AUDITOR, OWNER_A, key).getId()).isEqualTo(first.getId());
            assertThatThrownBy(() -> drafts.updateDraft(AUDITOR, OWNER_A, first.getId(), "refused", null))
                    .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
            assertThatThrownBy(() -> drafts.updateDraft(ADMIN_A, OWNER_A, second.getId(), "refused", null))
                    .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
            assertThat(drafts.updateDraft(ADMIN_A, OWNER_A, first.getId(), "revised-a", null).getConfigValue())
                    .isEqualTo("revised-a");
            assertThat(drafts.findDraft(ADMIN_A, OWNER_A, key).getConfigValue()).isEqualTo("revised-a");
            assertThat(drafts.findDraft(ADMIN_B, OWNER_B, key).getConfigValue()).isEqualTo("draft-b");
            assertThatThrownBy(() -> drafts.createDraft(ADMIN_A, OWNER_A, key, "duplicate", null))
                    .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                    .hasStackTraceContaining("uk_config_draft_scope_key");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM config_entries WHERE config_key=?", Integer.class, key))
                    .isEqualTo(3);

            GRANTS.set(Optional.empty());
            assertThatThrownBy(() -> drafts.findDraft(ADMIN_A, OWNER_A, key))
                    .isInstanceOfSatisfying(DcException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.INTERNAL_ERROR);
                        assertThat(e.isRetryable()).isTrue();
                    });
        } finally {
            GRANTS.set(Optional.of(APPROVED_GRANTS));
            jdbc.update("DELETE FROM config_entry_ownership WHERE config_key=?", key);
            jdbc.update("DELETE FROM config_entries WHERE config_key=?", key);
        }
    }

    @Test
    void draftHttpUsesVerifiedActiveScopeAndRejectsStaleWrites() throws Exception {
        String key = "fixture.http-draft";
        var jdbc = context.getBean(JdbcTemplate.class);
        var writers = Executors.newFixedThreadPool(2);
        try {
            var a = draftData(draftRequest(HttpMethod.POST, "", ADMIN_A, "ADMIN", draftJson(key, "draft-a")), 201);
            var b = draftData(draftRequest(HttpMethod.POST, "", ADMIN_B, "ADMIN", draftJson(key, "draft-b")), 201);
            var other = draftData(draftRequest(HttpMethod.POST, "", ADMIN_OTHER_MAISON, "ADMIN",
                    draftJson(key, "draft-other-maison")), 201);
            assertThat(a.path("version").asLong(-1)).isZero();
            assertThat(a.path("id").asLong()).isNotEqualTo(b.path("id").asLong()).isNotEqualTo(other.path("id").asLong());
            jdbc.update("INSERT INTO config_entries(config_key,config_value,scope) VALUES(?, 'historical', 'TENANT')", key);
            long historical = jdbc.queryForObject("SELECT id FROM config_entries WHERE config_key=? AND config_value='historical'", Long.class, key);
            String own = "/" + a.path("id").asLong();
            String foreign = "/" + b.path("id").asLong();
            String neighboring = "/" + other.path("id").asLong();

            var page = draftData(draftRequest(HttpMethod.GET, "?tenant=fixture-tenant-b&maison=other-maison&size=1",
                    ADMIN_A, "ADMIN", null), 200);
            assertThat(page.path("total").asLong()).isOne();
            assertThat(page.path("data").get(0).path("value").asText()).isEqualTo("draft-a");
            assertThat(draftData(draftRequest(HttpMethod.GET, own, AUDITOR, "ADMIN", null), 200).path("value").asText())
                    .isEqualTo("draft-a");
            for (String id : List.of(foreign, neighboring, "/" + historical)) {
                assertThat(draftRequest(HttpMethod.GET, id, ADMIN_A, "ADMIN", null).getStatusCode().value()).isEqualTo(404);
                assertThat(draftRequest(HttpMethod.PUT, id, ADMIN_A, "ADMIN", updateJson(0, "refused"))
                        .getStatusCode().value()).isEqualTo(404);
            }
            for (String denied : List.of(GROUP, NO_ACTIVE_SCOPE)) {
                assertThat(draftRequest(HttpMethod.GET, "", denied, "ADMIN", null).getStatusCode().value()).isEqualTo(403);
            }
            assertThat(draftRequest(HttpMethod.GET, "", "Bearer unknown", "ADMIN", null).getStatusCode().value()).isEqualTo(401);
            assertThat(draftRequest(HttpMethod.GET, "", ADMIN_A, null, null).getStatusCode().value()).isEqualTo(400);
            assertThat(draftRequest(HttpMethod.PUT, own, AUDITOR, "ADMIN", updateJson(0, "refused"))
                    .getStatusCode().value()).isEqualTo(403);
            assertThat(draftRequest(HttpMethod.POST, "", ADMIN_A, "ADMIN", draftJson(key, "duplicate"))
                    .getStatusCode().value()).isEqualTo(409);
            assertThat(draftRequest(HttpMethod.PUT, own, ADMIN_A, "ADMIN",
                    "{\"expectedVersion\":0,\"value\":\"refused\",\"scope\":\"GROUP\"}")
                    .getStatusCode().value()).isEqualTo(400);
            assertThat(draftRequest(HttpMethod.PUT, own, ADMIN_A, "ADMIN",
                    "{\"expectedVersion\":0,\"value\":\"first\",\"value\":\"second\"}")
                    .getStatusCode().value()).isEqualTo(400);
            for (String invalidVersion : List.of("0.5", "\"0\"", "null", "-1", "9223372036854775808")) {
                assertThat(draftRequest(HttpMethod.PUT, own, ADMIN_A, "ADMIN",
                        "{\"expectedVersion\":%s,\"value\":\"refused\"}".formatted(invalidVersion))
                        .getStatusCode().value()).isEqualTo(400);
            }

            var start = new CyclicBarrier(2);
            var first = writers.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return draftRequest(HttpMethod.PUT, own, ADMIN_A, "ADMIN", updateJson(0, "first"));
            });
            var second = writers.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return draftRequest(HttpMethod.PUT, own, ADMIN_A, "ADMIN", updateJson(0, "second"));
            });
            var firstReply = first.get(15, TimeUnit.SECONDS);
            var secondReply = second.get(15, TimeUnit.SECONDS);
            assertThat(List.of(firstReply.getStatusCode().value(), secondReply.getStatusCode().value()))
                    .containsExactlyInAnyOrder(200, 409);
            var winner = draftData(firstReply.getStatusCode().value() == 200 ? firstReply : secondReply, 200);
            assertThat(winner.path("version").asLong(-1)).isEqualTo(1);
            assertThat(draftData(draftRequest(HttpMethod.GET, own, ADMIN_A, "ADMIN", null), 200)).isEqualTo(winner);
            assertThat(draftData(draftRequest(HttpMethod.GET, foreign, ADMIN_B, "ADMIN", null), 200)).isEqualTo(b);
            assertThat(draftData(draftRequest(HttpMethod.GET, neighboring, ADMIN_OTHER_MAISON, "ADMIN", null), 200)).isEqualTo(other);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM config_entries WHERE config_key=?", Long.class, key)).isEqualTo(4);
            assertThat(http.getForEntity("/admin/api/v1/sc/configs", String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        } finally {
            writers.shutdownNow();
            assertThat(writers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
            jdbc.update("DELETE FROM config_entry_ownership WHERE config_key=?", key);
            jdbc.update("DELETE FROM config_entries WHERE config_key=?", key);
        }
    }

    private ResponseEntity<String> draftRequest(HttpMethod method, String suffix, String bearer, String channel, String body) {
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, bearer);
        if (channel != null) {
            headers.set("X-Channel", channel);
        }
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        return http.exchange(DRAFTS + suffix, method, new HttpEntity<>(body, headers), String.class);
    }

    private JsonNode draftData(ResponseEntity<String> response, int status) throws IOException {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(status);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        return mapper.readTree(response.getBody()).required("data");
    }

    private static String draftJson(String key, String value) {
        return "{\"key\":\"%s\",\"value\":\"%s\"}".formatted(key, value);
    }

    private static String updateJson(long version, String value) {
        return "{\"expectedVersion\":%d,\"value\":\"%s\"}".formatted(version, value);
    }

    @Test
    void matchingDraftKeysCompeteOnlyWithinTheSameTenant() throws Exception {
        var drafts = context.getBean(ManagementConfigurationDrafts.class);
        var jdbc = context.getBean(JdbcTemplate.class);
        var transactions = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        var openInsert = new CountDownLatch(1);
        var competingWrite = new CountDownLatch(1);
        var finishFirst = new CountDownLatch(1);
        var writerPool = Executors.newFixedThreadPool(3);
        String key = "fixture.concurrent-draft";
        try {
            var first = writerPool.submit(() -> transactions.execute(status -> {
                var saved = drafts.createDraft(ADMIN_A, OWNER_A, key, "tenant-a", null);
                context.getBean(ConfigEntryRepository.class).flush();
                openInsert.countDown();
                await(finishFirst, "release of the first open insert");
                return saved.getId();
            }));
            await(openInsert, "first draft flushed before commit");
            var competing = writerPool.submit(() -> {
                competingWrite.countDown();
                return drafts.createDraft(ADMIN_A, OWNER_A, key, "duplicate-a", null);
            });
            await(competingWrite, "same-scope competing writer");
            var independent = writerPool.submit(() -> drafts.createDraft(ADMIN_B, OWNER_B, key, "tenant-b", null));
            var tenantB = independent.get(10, TimeUnit.SECONDS);
            assertThat(drafts.findDraft(ADMIN_B, OWNER_B, key).getId()).isEqualTo(tenantB.getId());
            assertThatThrownBy(() -> drafts.findDraft(ADMIN_A, OWNER_A, key))
                    .isInstanceOfSatisfying(DcException.class, error ->
                            assertThat(error.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
            assertThat(competing.isDone()).isFalse();

            finishFirst.countDown();
            var tenantAId = first.get(10, TimeUnit.SECONDS);
            assertThatThrownBy(() -> competing.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasRootCauseInstanceOf(SQLIntegrityConstraintViolationException.class)
                    .hasStackTraceContaining("uk_config_draft_scope_key");
            assertThat(drafts.findDraft(ADMIN_A, OWNER_A, key).getId()).isEqualTo(tenantAId);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM config_entries WHERE config_key=?", Integer.class, key))
                    .isEqualTo(2);
        } finally {
            finishFirst.countDown();
            writerPool.shutdownNow();
            assertThat(writerPool.awaitTermination(15, TimeUnit.SECONDS)).isTrue();
            jdbc.update("DELETE FROM config_entry_ownership WHERE config_key=?", key);
            jdbc.update("DELETE FROM config_entries WHERE config_key=?", key);
        }
    }

    private static void await(CountDownLatch latch, String checkpoint) {
        try {
            assertThat(latch.await(20, TimeUnit.SECONDS)).as(checkpoint).isTrue();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(checkpoint, failure);
        }
    }

    @Test
    void otherApplicationsCannotInstallRepositoriesIntoTheGovernanceRuntime() {
        for (String bean : new String[]{
                "orderRepository",
                "paymentRepository",
                "adapterRepository",
                "approvalRepository",
                "fieldMappingRepository",
                "adminController"
        }) {
            assertThat(context.containsBean(bean)).as("bean %s", bean).isFalse();
        }
        for (String repository : new String[]{
                "com.deepcommerce.order.domain.repository.OrderRepository",
                "com.deepcommerce.payment.domain.repository.PaymentRepository",
                "com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository"
        }) {
            assertThat(ClassUtils.isPresent(repository, getClass().getClassLoader()))
                    .as("class %s", repository).isFalse();
        }
    }

    /** Exercise the normal application beans and owned DB/broker, including the writer's transaction proxy. */
    private static void verifyOutboxDelivery(org.springframework.context.ApplicationContext writerContext,
                                             org.springframework.context.ApplicationContext relayContext) {
        var admin = relayContext.getBean(org.springframework.amqp.rabbit.core.RabbitAdmin.class);
        var rabbit = relayContext.getBean(org.springframework.amqp.rabbit.core.RabbitTemplate.class);
        var queue = "runtime-outbox-" + java.util.UUID.randomUUID();
        admin.declareQueue(new org.springframework.amqp.core.Queue(queue, false));
        admin.declareBinding(new org.springframework.amqp.core.Binding(queue,
                org.springframework.amqp.core.Binding.DestinationType.QUEUE, "domain.events", queue, null));
        var tx = new org.springframework.transaction.support.TransactionTemplate(
                writerContext.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        var writer = writerContext.getBean(com.deepcommerce.platform.outbox.OutboxWriter.class);
        var event = tx.execute(status -> writer.append(new com.deepcommerce.platform.outbox.OutboxCreationFacts(
                "runtime-fixture-tenant", "runtime-fixture-source", 1L, "runtime-origin-trace", "synthetic-approved-release",
                null, null, null, null), "fixture", "runtime-aggregate", "fixture.runtime.v1", "{}", queue));
        try {
            relayContext.getBean(com.deepcommerce.platform.outbox.OutboxRelayPoller.class).pollAndRelay();
            var message = rabbit.receive(queue, 5000);
            assertThat(message).isNotNull();
            assertThat(message.getMessageProperties().getMessageId()).isEqualTo(event.getEventId());
            assertThat(new String(message.getBody(), StandardCharsets.UTF_8))
                    .contains("runtime-fixture-tenant", "runtime-origin-trace", "synthetic-approved-release");
            assertThat(writerContext.getBean(com.deepcommerce.platform.outbox.OutboxEventRepository.class)
                    .findById(event.getId()).orElseThrow().getProcessedAt()).isNotNull();
            var scheduler = relayContext.getBean(org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor.class);
            assertThat(scheduler.getScheduledTasks()).hasSize(1);
            // Prove the normal owner beans share an atomic Inbox transaction, including across API/Worker contexts.
            var inboxId = "inbox-" + java.util.UUID.randomUUID();
            var envelope = io.cloudevents.core.builder.CloudEventBuilder.v1().withId(inboxId)
                    .withSource(java.net.URI.create("/runtime-inbox-fixture")).withSubject(inboxId)
                    .withType("fixture.inbox.v1").withExtension("tenantid", "runtime-fixture-tenant")
                    .withExtension("aggregateversion", "1").build();
            var ownerJdbc = writerContext.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
            try {
                assertThat(writerContext.getBean(com.deepcommerce.platform.consumer.InboxProcessor.class)
                        .consume("runtime-fixture-consumer", "fixture.inbox.v1", envelope, ignored ->
                                ownerJdbc.update("INSERT INTO idempotency_records(idempotency_key,in_flight,expires_at) "
                                        + "VALUES(?,false,TIMESTAMPADD(HOUR,1,UTC_TIMESTAMP(3)))", inboxId)))
                        .isEqualTo(com.deepcommerce.platform.consumer.InboxProcessor.Outcome.APPLIED);
                assertThat(relayContext.getBean(com.deepcommerce.platform.consumer.InboxProcessor.class)
                        .consume("runtime-fixture-consumer", "fixture.inbox.v1", envelope, ignored -> {
                            throw new IllegalStateException("Duplicate handler must not run");
                        })).isEqualTo(com.deepcommerce.platform.consumer.InboxProcessor.Outcome.DUPLICATE);
                assertThat(ownerJdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records WHERE idempotency_key=?",
                        Integer.class, inboxId)).isEqualTo(1);
            } finally {
                ownerJdbc.update("DELETE FROM consumed_events WHERE event_id=? AND tenant_id='runtime-fixture-tenant' "
                        + "AND handler_name='runtime-fixture-consumer'", inboxId);
                ownerJdbc.update("DELETE FROM inbox_aggregate_versions WHERE aggregate_id=? AND tenant_id='runtime-fixture-tenant' "
                        + "AND consumer_name='runtime-fixture-consumer'", inboxId);
                ownerJdbc.update("DELETE FROM idempotency_records WHERE idempotency_key=?", inboxId);
            }
        } finally {
            admin.deleteQueue(queue);
            writerContext.getBean(org.springframework.jdbc.core.JdbcTemplate.class)
                    .update("DELETE FROM outbox_events WHERE event_id=?", event.getEventId());
        }
    }
}
