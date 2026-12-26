package com.deepcommerce.platform.consumer;

import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import jakarta.persistence.*;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import javax.sql.DataSource;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

/** Real canonical MySQL + Hibernate effects and JDBC inbox use the same transaction manager/connection. */
@Testcontainers
class InboxAtomicityMySqlTest {
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29").withDatabaseName("inbox_atomicity");
    static AnnotationConfigApplicationContext context;
    static InboxProcessor inbox;
    static JdbcTemplate jdbc;
    static EntityManager effects;

    @BeforeAll static void open() {
        context = new AnnotationConfigApplicationContext(Database.class);
        inbox = context.getBean(InboxProcessor.class);
        jdbc = new JdbcTemplate(context.getBean(DataSource.class));
        effects = SharedEntityManagerCreator.createSharedEntityManager(context.getBean(EntityManagerFactory.class));
    }
    @AfterAll static void close() { if (context != null) context.close(); }
    @BeforeEach void reset() {
        jdbc.update("DELETE FROM consumed_events");
        jdbc.update("DELETE FROM inbox_aggregate_versions");
        jdbc.update("DELETE FROM inbox_fixture_effects");
        jdbc.update("INSERT INTO inbox_fixture_effects(id,payment_no,amount,currency,status) VALUES(1,'SYNTHETIC-A',0,'CNY','PENDING'),(2,'SYNTHETIC-B',0,'CNY','PENDING')");
    }

    @Test void mismatchedManagerLeavesNoReservationAndOriginalDeliveryCanRecover() {
        var own = (DriverManagerDataSource) context.getBean(DataSource.class);
        var separate = new DriverManagerDataSource(own.getUrl(), own.getUsername(), own.getPassword());
        var wrong = new InboxProcessor(own, new org.springframework.jdbc.datasource.DataSourceTransactionManager(separate));
        var message = event("wrong-manager", "tenant-A", 1);
        assertThatThrownBy(() -> wrong.consume("orders", "fixture.changed.v1", message, ignored -> {
            jdbc.update("UPDATE inbox_fixture_effects SET amount=42 WHERE id=1");
            throw new IllegalStateException("late handler failure");
        })).isInstanceOf(IllegalStateException.class).hasMessageContaining("writable transaction");
        assertAmount(1, "0.00");
        assertThat(count("consumed_events")).isZero();
        assertThat(count("inbox_aggregate_versions")).isZero();
        assertThat(consume("orders", message, ignored -> increment(1))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertAmount(1, "1.00");
    }

    @Test void synchronizedManualCommitConnectionCannotSplitJpaEffectsFromInbox() {
        var own = (DriverManagerDataSource) context.getBean(DataSource.class);
        var secondary = new DriverManagerDataSource(own.getUrl(), own.getUsername(), own.getPassword()) {
            @Override public java.sql.Connection getConnection() throws java.sql.SQLException {
                var connection = super.getConnection();
                connection.setAutoCommit(false);
                return connection;
            }
        };
        var other = new JdbcTemplate(secondary);
        var manager = context.getBean(PlatformTransactionManager.class);
        var outer = new TransactionTemplate(manager);
        var wrong = new InboxProcessor(secondary, manager);
        var message = event("synchronized-only", "tenant-A", 1);
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(() -> outer.executeWithoutResult(status -> {
                other.queryForObject("SELECT 1", Integer.class);
                assertThat(org.springframework.transaction.support.TransactionSynchronizationManager
                        .hasResource(secondary)).isTrue();
                wrong.consume("orders", message.getType(), message, ignored -> increment(1));
            })).isInstanceOf(IllegalStateException.class).hasMessageContaining("writable transaction");
        }
        assertAmount(1, "0.00");
        assertThat(count("consumed_events")).isZero();
        assertThat(count("inbox_aggregate_versions")).isZero();
        assertThat(consume("orders", message, ignored -> increment(1))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(consume("orders", message, ignored -> increment(1))).isEqualTo(InboxProcessor.Outcome.DUPLICATE);
        assertAmount(1, "1.00");
        assertThat(count("consumed_events")).isOne();
        assertThat(count("inbox_aggregate_versions")).isOne();
    }

    @Test void concurrentIdenticalEventsProduceOneCommittedBusinessEffect() throws Exception {
        var event = event("event-1", "tenant-A", 7);
        var ready = new CountDownLatch(8);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(8);
        try {
            var results = new ArrayList<Future<InboxProcessor.Outcome>>();
            for (int n=0;n<8;n++) results.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                var independent = new InboxProcessor(context.getBean(DataSource.class), context.getBean(PlatformTransactionManager.class));
                return independent.consume("projection-A", "fixture.changed.v1", event, ignored -> increment(1));
            }));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var outcomes = new ArrayList<InboxProcessor.Outcome>();
            for (var result : results) outcomes.add(result.get(20, TimeUnit.SECONDS));
            assertThat(outcomes.stream().filter(value -> value == InboxProcessor.Outcome.APPLIED).count()).isEqualTo(1);
            assertThat(outcomes.stream().filter(value -> value == InboxProcessor.Outcome.DUPLICATE).count()).isEqualTo(7);
        } finally { pool.shutdownNow(); }
        assertAmount(1, "1.00");
        assertThat(count("consumed_events")).isEqualTo(1);
        assertThat(count("inbox_aggregate_versions")).isEqualTo(1);
    }

    @Test void independentConsumersCanConcurrentlyApplyTheSameEventToTheirOwnProjections() throws Exception {
        var event = event("shared-event", "tenant-A", 7);
        var start = new CountDownLatch(1);
        var bothHandlers = new CountDownLatch(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> {
                start.await();
                return consume("projection-A", event, ignored -> {
                    increment(1);
                    bothHandlers.countDown();
                    if (!bothHandlers.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Consumers were unexpectedly serialized");
                });
            });
            var second = pool.submit(() -> {
                start.await();
                return consume("projection-B", event, ignored -> {
                    increment(2);
                    bothHandlers.countDown();
                    if (!bothHandlers.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Consumers were unexpectedly serialized");
                });
            });
            start.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(InboxProcessor.Outcome.APPLIED);
            assertThat(second.get(15, TimeUnit.SECONDS)).isEqualTo(InboxProcessor.Outcome.APPLIED);
        } finally { pool.shutdownNow(); }
        assertAmount(1, "1.00");
        assertAmount(2, "1.00");
        assertThat(count("consumed_events")).isEqualTo(2);
    }

    @Test void sameEventIsLegitimateForEachConsumerAndTenantIncludingCaseDifferences() {
        var a = event("same-ID", "tenant-A", 7);
        assertThat(consume("consumer-A", a, ignored -> increment(1))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(consume("consumer-B", a, ignored -> increment(1))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(consume("consumer-A", event("same-ID", "tenant-a", 7), ignored -> increment(2))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(consume("consumer-a", a, ignored -> increment(1))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertAmount(1, "3.00");
        assertAmount(2, "1.00");
        assertThat(count("consumed_events")).isEqualTo(4);
    }

    @Test void olderOrEqualVersionCannotOverwriteNewerStateAndRemainsDurablyAccounted() {
        var newer = event("newer", "tenant-A", 12);
        assertThat(consume("consumer", newer, ignored -> setAmount(1, 12))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(consume("consumer", event("older", "tenant-A", 11), ignored -> setAmount(1, 11))).isEqualTo(InboxProcessor.Outcome.STALE);
        assertThat(consume("consumer", event("equal", "tenant-A", 12), ignored -> setAmount(1, 99))).isEqualTo(InboxProcessor.Outcome.STALE);
        assertAmount(1, "12.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events WHERE outcome='STALE'", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT last_version FROM inbox_aggregate_versions", Long.class)).isEqualTo(12);
        assertThat(consume("consumer", event("next", "tenant-A", 13), ignored -> setAmount(1, 13))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertAmount(1, "13.00");
        assertThat(jdbc.queryForObject("SELECT last_version FROM inbox_aggregate_versions", Long.class)).isEqualTo(13);
        assertThat(jdbc.queryForObject("SELECT last_event_id FROM inbox_aggregate_versions", String.class)).isEqualTo("next");
    }

    @Test void failedHandlerRollsBackFlushedJpaEffectsInboxAndCursorThenOriginalIdRecovers() {
        var event = event("retry-original-ID", "tenant-A", 4);
        assertThatThrownBy(() -> consume("consumer", event, ignored -> {
            increment(1);
            effects.flush();
            throw new java.io.IOException("synthetic handler failure after SQL");
        })).hasMessageContaining("retry with the original event ID");
        assertAmount(1, "0.00");
        assertThat(count("consumed_events")).isZero();
        assertThat(count("inbox_aggregate_versions")).isZero();
        var restarted = new InboxProcessor(context.getBean(DataSource.class), context.getBean(PlatformTransactionManager.class));
        assertThat(restarted.consume("consumer", "fixture.changed.v1", event, ignored -> increment(1))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(consume("consumer", event, ignored -> increment(1))).isEqualTo(InboxProcessor.Outcome.DUPLICATE);
        assertAmount(1, "1.00");
    }

    @Test void databaseCompletionFailureRollsBackTheAdvancedCursorAndFlushedBusinessState() {
        consume("consumer", event("initial", "tenant-A", 1), ignored -> setAmount(1, 1));
        jdbc.execute("ALTER TABLE consumed_events ADD CONSTRAINT inbox_completion_fault "
                + "CHECK(outcome <> 'APPLIED' OR event_id <> 'completion-retry')");
        var retry = event("completion-retry", "tenant-A", 2);
        try {
            assertThatThrownBy(() -> consume("consumer", retry, ignored -> {
                setAmount(1, 2);
                effects.flush();
            })).isInstanceOf(org.springframework.dao.DataAccessException.class);
        } finally { jdbc.execute("ALTER TABLE consumed_events DROP CHECK inbox_completion_fault"); }
        assertAmount(1, "1.00");
        assertThat(count("consumed_events")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT last_version FROM inbox_aggregate_versions", Long.class)).isEqualTo(1);
        assertThat(consume("consumer", retry, ignored -> setAmount(1, 2))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertAmount(1, "2.00");
        assertThat(jdbc.queryForObject("SELECT last_version FROM inbox_aggregate_versions", Long.class)).isEqualTo(2);
    }

    @Test void concurrentOldDeliveryWaitsForNewerAggregateCommit() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var newer = pool.submit(() -> consume("consumer", event("newer", "tenant-A", 10), ignored -> {
                setAmount(1, 10);
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("test coordination timeout");
            }));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            var older = pool.submit(() -> consume("consumer", event("older", "tenant-A", 9), ignored -> setAmount(1, 9)));
            release.countDown();
            assertThat(newer.get(15, TimeUnit.SECONDS)).isEqualTo(InboxProcessor.Outcome.APPLIED);
            assertThat(older.get(15, TimeUnit.SECONDS)).isEqualTo(InboxProcessor.Outcome.STALE);
        } finally { release.countDown(); pool.shutdownNow(); }
        assertAmount(1, "10.00");
    }

    @Test void existingCallerTransactionRollbackAlsoRollsBackInboxAndBusiness() {
        var tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        tx.executeWithoutResult(status -> {
            consume("consumer", event("outer-rollback", "tenant-A", 1), ignored -> increment(1));
            effects.flush();
            status.setRollbackOnly();
        });
        assertAmount(1, "0.00");
        assertThat(count("consumed_events")).isZero();
        assertThat(count("inbox_aggregate_versions")).isZero();
    }

    @Test void absentTenantInvalidVersionAndWrongTypeHaveNoSideEffectOrInventedRecord() {
        var missingTenant = CloudEventBuilder.from(event("missing", "tenant-A", 1)).withoutExtension("tenantid").build();
        assertThatThrownBy(() -> consume("consumer", missingTenant, ignored -> increment(1))).hasMessageContaining("tenant");
        var badVersion = CloudEventBuilder.from(event("bad-version", "tenant-A", 1)).withExtension("aggregateversion", "-1").build();
        assertThatThrownBy(() -> consume("consumer", badVersion, ignored -> increment(1))).hasMessageContaining("version");
        var wrong = CloudEventBuilder.from(event("wrong-type", "tenant-A", 1)).withType("unexpected.event").build();
        assertThatThrownBy(() -> consume("consumer", wrong, ignored -> increment(1))).hasMessageContaining("Event type mismatch");
        assertAmount(1, "0.00");
        assertThat(count("consumed_events")).isZero();
    }

    @Test void alteredEnvelopeCannotReuseACommittedEventId() {
        var original = event("immutable-ID", "tenant-A", 5);
        consume("consumer", original, ignored -> increment(1));
        var altered = CloudEventBuilder.from(original).withData("application/json", "{\"changed\":true}".getBytes(StandardCharsets.UTF_8)).build();
        assertThatThrownBy(() -> consume("consumer", altered, ignored -> increment(1))).hasMessageContaining("different envelope");
        assertAmount(1, "1.00");
        assertThat(count("consumed_events")).isEqualTo(1);
    }

    @Test void opaqueEventAndAggregateIdentifiersKeepSignificantTrailingSpaces() {
        var original = event("opaque-event", "tenant-A", 12);
        var distinct = CloudEventBuilder.from(event("opaque-event ", "tenant-A", 1))
                .withSubject(original.getSubject() + " ").build();
        assertThat(consume("consumer", original, ignored -> increment(1))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(consume("consumer", distinct, ignored -> increment(2))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(consume("consumer", distinct, ignored -> increment(2))).isEqualTo(InboxProcessor.Outcome.DUPLICATE);
        assertAmount(1, "1.00");
        assertAmount(2, "1.00");
        assertThat(count("consumed_events")).isEqualTo(2);
        assertThat(count("inbox_aggregate_versions")).isEqualTo(2);
    }

    @Test void invalidTenantAndConsumerIdentifiersCannotCreateAnInboxScope() {
        var padded = event("padded-tenant", "tenant-A ", 1);
        var numeric = CloudEventBuilder.from(event("numeric-tenant", "tenant-A", 1))
                .withExtension("tenantid", 17).build();
        assertThatThrownBy(() -> consume("consumer", padded, ignored -> increment(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("tenantId");
        assertThatThrownBy(() -> consume("consumer", numeric, ignored -> increment(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("tenant must be a string");
        assertThatThrownBy(() -> consume("consumer ", event("padded-consumer", "tenant-A", 1), ignored -> increment(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("consumer");
        assertThat(count("consumed_events")).isZero();
        assertThat(count("inbox_aggregate_versions")).isZero();
        assertAmount(1, "0.00");
    }

    @Test void unresolvedLegacyConsumerAndIdRefuseReplayWithoutGlobalCrossConsumerDedupe() {
        jdbc.update("INSERT INTO consumed_events(event_id,event_type,handler_name) VALUES('Legacy-ID','fixture.changed.v1','consumer-A')");
        assertThatThrownBy(() -> consume("consumer-A", event("Legacy-ID", "tenant-A", 2), ignored -> increment(1)))
                .hasMessageContaining("explicit tenant reconciliation");
        // The derived lookup keeps the table's original case-insensitive event-ID collation.
        assertThatThrownBy(() -> consume("consumer-A", event("legacy-id", "tenant-B", 2), ignored -> increment(2)))
                .hasMessageContaining("explicit tenant reconciliation");
        assertAmount(1, "0.00");
        assertAmount(2, "0.00");
        assertThat(count("inbox_aggregate_versions")).isZero();
        assertThat(consume("consumer-B", event("Legacy-ID", "tenant-A", 2), ignored -> increment(1)))
                .isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(consume("consumer-a", event("Legacy-ID", "tenant-A", 2), ignored -> increment(1)))
                .isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM consumed_events WHERE tenant_id IS NULL", Integer.class)).isEqualTo(1);
        assertThat(count("consumed_events")).isEqualTo(3);
        assertAmount(1, "2.00");
    }

    @Test void newScopedEventIdsAreCaseSensitiveWhileLegacyLookupRetainsOriginalCollation() {
        assertThat(consume("consumer", event("Case-ID", "tenant-A", 1), ignored -> increment(1))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertThat(consume("consumer", event("case-id", "tenant-A", 2), ignored -> increment(1))).isEqualTo(InboxProcessor.Outcome.APPLIED);
        assertAmount(1, "2.00");
        assertThat(count("consumed_events")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT c.COLLATION_NAME=t.TABLE_COLLATION FROM information_schema.COLUMNS c "
                + "JOIN information_schema.TABLES t ON t.TABLE_SCHEMA=c.TABLE_SCHEMA AND t.TABLE_NAME=c.TABLE_NAME "
                + "WHERE c.TABLE_SCHEMA=DATABASE() AND c.TABLE_NAME='consumed_events' AND c.COLUMN_NAME='legacy_event_id'",
                Boolean.class)).isTrue();
    }

    @Test void actualBaseHandlerUsesTheSameAtomicBoundaryWithoutProxyOrSelfInvocationAssumptions() {
        var handler = new IdempotentEventHandler(inbox) {
            @Override public String getEventType() { return "fixture.changed.v1"; }
            @Override protected void doHandle(CloudEvent event) { increment(1); }
        };
        var event = event("base-handler", "tenant-A", 1);
        handler.consume(event);
        handler.consume(event);
        assertAmount(1, "1.00");
        assertThat(count("consumed_events")).isEqualTo(1);
    }

    private static InboxProcessor.Outcome consume(String consumer, CloudEvent event, InboxProcessor.Handler handler) {
        return inbox.consume(consumer, "fixture.changed.v1", event, handler);
    }
    private static CloudEvent event(String id, String tenant, long version) {
        return CloudEventBuilder.v1().withId(id).withSource(URI.create("/synthetic-payment"))
                .withType("fixture.changed.v1").withSubject("synthetic-aggregate")
                .withTime(OffsetDateTime.parse("2026-01-02T03:04:05Z"))
                .withExtension("tenantid", tenant).withExtension("aggregateversion", Long.toString(version))
                .withExtension("traceid", "synthetic-origin-trace").withExtension("releaseid", "synthetic-approved-release")
                .withData("application/json", "{}".getBytes(StandardCharsets.UTF_8)).build();
    }
    private static void increment(long id) { var row = effects.find(Effect.class, id); row.amount = row.amount.add(BigDecimal.ONE); }
    private static void setAmount(long id, long value) { effects.find(Effect.class, id).amount = BigDecimal.valueOf(value); }
    private static int count(String table) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class); }
    private static void assertAmount(long id, String value) {
        assertThat(jdbc.queryForObject("SELECT amount FROM inbox_fixture_effects WHERE id=?", BigDecimal.class, id)).isEqualByComparingTo(value);
    }

    @Entity @Table(name="inbox_fixture_effects")
    static class Effect {
        @Id Long id;
        @Column(precision=18,scale=2) BigDecimal amount;
    }
    @Configuration(proxyBeanMethods=false) @Import(InboxProcessor.class)
    static class Database {
        @Bean DataSource dataSource() {
            var ds = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            new ApplicationMigrationComposer().prepare("management", ds).migrate();
            new JdbcTemplate(ds).execute("CREATE TABLE inbox_fixture_effects (id BIGINT PRIMARY KEY, "
                    + "payment_no VARCHAR(64), amount DECIMAL(18,2), currency VARCHAR(3), status VARCHAR(16)) ENGINE=InnoDB");
            return ds;
        }
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(ds);
            factory.setPackagesToScan("com.deepcommerce.platform.consumer");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.jdbc.time_zone","UTC"));
            return factory;
        }
        @Bean PlatformTransactionManager transactionManager(EntityManagerFactory emf) { return new JpaTransactionManager(emf); }
    }
}
