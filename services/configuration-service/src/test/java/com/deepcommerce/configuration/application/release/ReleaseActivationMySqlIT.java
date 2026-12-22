package com.deepcommerce.configuration.application.release;

import com.deepcommerce.configuration.application.service.ApprovalAuthority.Publication;
import com.deepcommerce.platform.release.ReleaseManifest;
import com.deepcommerce.configuration.application.release.ReleaseAuthority.*;
import com.deepcommerce.configuration.application.release.JdbcReleaseAuthority.*;
import com.deepcommerce.platform.release.ReleaseManifest.*;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import static com.deepcommerce.configuration.application.service.ApprovalAuthority.INITIAL_BASELINE;

import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/** Run explicitly on disposable loopback MySQL 8. Exercise the proposed Management V8 before its registration on the reviewed MySQL chain. */
class ReleaseActivationMySqlIT {
    private static final Workspace SCOPE = new Workspace("T1", "Maison");
    private static final Workspace OTHER = new Workspace("T1", "maison");
    private static final Components FIRST = components("1");
    private static final Components SECOND = components("2");
    private final Map<Long, ReleaseManifest> approvals = new ConcurrentHashMap<>();
    private Runnable afterPublisher = () -> {};
    private java.util.function.Consumer<Application> afterRead = app -> {};
    private JdbcTemplate db;
    private ReleaseActivationService service;
    private DriverManagerDataSource source;

    private void checkPublication(String credential, Publication publication) {
        assertTrue(org.springframework.transaction.support.TransactionSynchronizationManager.hasResource(source));
        if (!"publisher".equals(credential) || !"employee".equals(publication.subject())) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var expected = approvals.get(publication.draftId());
        assertEquals(new Publication("employee", SCOPE.tenant(), SCOPE.maison(), expected.draftId(),
                expected.draftVersion(), expected.approval(), expected.contentSha256(), expected.baseline(),
                expected.validationSha256()), publication);
    }

    private final ReleaseAuthority authority = new ReleaseAuthority() {
        public Optional<Publisher> lockPublisher(String credential, long draftId, Operation operation) {
            if (operation == Operation.ACTIVATE) afterPublisher.run();
            return switch (credential) {
                case "publisher" -> Optional.of(new Publisher(SCOPE, "employee"));
                case "switched" -> Optional.of(new Publisher(SCOPE, "another-employee"));
                case "malformed" -> Optional.of(new Publisher(SCOPE, "employee*"));
                case "other" -> Optional.of(new Publisher(OTHER, "employee"));
                case "prepare-only" -> operation == Operation.PREPARE
                        ? Optional.of(new Publisher(SCOPE, "writer")) : Optional.empty();
                default -> Optional.empty();
            };
        }
        public Optional<ReleaseManifest> lockApproved(String credential, long draftId, String approval) {
            return Optional.ofNullable(approvals.get(draftId));
        }
        public List<Acknowledgement> lockReadiness(Ready expected) {
            assertTrue(org.springframework.transaction.support.TransactionSynchronizationManager.hasResource(source));
            var rows = db.query("""
                    SELECT * FROM fixture_delivery WHERE lookup_id=? AND slot=? FOR UPDATE
                    """, (rs, i) -> new Acknowledgement(
                    new Ready(new Workspace(rs.getString("tenant"), rs.getString("maison")),
                            Application.valueOf(rs.getString("claimed_app")), rs.getString("manifest_id")),
                    Application.valueOf(rs.getString("verified_app")),
                    new Components(rs.getString("configuration"), rs.getString("rules_digest"),
                            rs.getString("workflow"), rs.getString("connector")),
                    Delivery.valueOf(rs.getString("state")), rs.getLong("issued"), rs.getLong("expires")),
                    expected.releaseId(), expected.application().name());
            afterRead.accept(expected.application());
            return rows;
        }
    };

    @BeforeEach
    void setup() {
        int port = Integer.parseInt(System.getenv("CE_APPROVAL_MYSQL_PORT"));
        assertTrue(port > 0 && port <= 65535);
        String password = System.getenv("CE_APPROVAL_MYSQL_PASSWORD");
        assertTrue(password != null && !password.isBlank());
        String url = "jdbc:mysql://127.0.0.1:" + port + "/";
        String options = "?sslMode=REQUIRED&connectTimeout=3000&socketTimeout=15000&connectionTimeZone=UTC";
        var admin = new JdbcTemplate(new DriverManagerDataSource(url + options, "ce_approval_it", password));
        assertTrue(admin.queryForObject("SELECT VERSION()", String.class).startsWith("8."));
        String schema = "ce_approval_it_" + UUID.randomUUID().toString().replace("-", "");
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin");
        source = new DriverManagerDataSource(url + schema + options, "ce_approval_it", password);
        db = new JdbcTemplate(source);
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("release/V8__configuration_releases.sql"))
                .execute(source);
        db.update("INSERT INTO config_release_heads VALUES ('T1','Maison',NULL),('T1','maison',NULL)");
        // Local stand-in for the authenticated delivery source. Keep selectors separate from evidence.
        db.execute("""
                CREATE TABLE fixture_delivery (
                    lookup_id CHAR(64), slot VARCHAR(32), tenant VARCHAR(64), maison VARCHAR(64),
                    claimed_app VARCHAR(32), verified_app VARCHAR(32), manifest_id CHAR(64),
                    configuration CHAR(64), rules_digest CHAR(64), workflow CHAR(64), connector CHAR(64),
                    state VARCHAR(16), issued BIGINT, expires BIGINT, INDEX delivery_key(lookup_id,slot)
                ) ENGINE=InnoDB
                """);
        service = restart();
    }

    private ReleaseActivationService restart() {
        return new ReleaseActivationService(db, new DataSourceTransactionManager(source), authority, this::checkPublication);
    }

    private static Components components(String version) {
        return new Components(version.repeat(64), "b".repeat(64), "c".repeat(64), "d".repeat(64));
    }

    private String prepare(long draft, String base, Components components, String rollback) {
        var m = new ReleaseManifest(SCOPE, base, draft, 1, "APR" + draft, "a".repeat(64),
                "e".repeat(64), "f".repeat(64), components, rollback);
        approvals.put(draft, m);
        return service.prepare("publisher", draft, m.approval());
    }

    private void ready(String id) {
        db.update("DELETE FROM fixture_delivery WHERE lookup_id=?", id);
        for (var app : Application.values()) delivery(id, app, new Ready(SCOPE, app, id));
    }

    private void delivery(String id, Application slot, Ready target) {
        var parts = ReleaseManifest.decode(db.queryForObject(
                "SELECT manifest FROM config_releases WHERE release_id=?", byte[].class, id), id).components();
        db.update("""
                INSERT INTO fixture_delivery VALUES (?,?,?,?,?,?,?,?,?,?,?,'READY',UNIX_TIMESTAMP()-1,UNIX_TIMESTAMP()+600)
                """, id, slot.name(), target.workspace().tenant(), target.workspace().maison(),
                target.application().name(), slot.name(), target.releaseId(), parts.configuration(),
                parts.rules(), parts.workflow(), parts.connectorCompatibility());
    }

    private String head() {
        return db.queryForObject("SELECT active_id FROM config_release_heads WHERE maison_id='Maison'", String.class);
    }

    private int receipts() {
        return db.queryForObject("SELECT COUNT(*) FROM config_release_activations", Integer.class);
    }

    private void rejected(DcErrorCode code, Runnable call) {
        assertEquals(code, assertThrows(DcException.class, call::run).getErrorCode());
    }

    private Workload workload(Application app) {
        return new Workload("service/" + app, "assignment-" + app);
    }

    private JdbcReleaseAuthority deliveries(Workload caller) {
        return new JdbcReleaseAuthority(db, new DataSourceTransactionManager(source), authority,
                () -> Optional.ofNullable(caller));
    }

    private ReleaseActivationService durableService() {
        return new ReleaseActivationService(db, new DataSourceTransactionManager(source), deliveries(null),
                this::checkPublication);
    }

    private String provisionDeliveries() {
        var migration = new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("release/V9__release_deliveries.sql"));
        migration.execute(source);
        migration.execute(source);
        for (var app : Application.values()) {
            var binding = workload(app);
            db.update("INSERT INTO config_release_workloads VALUES ('T1','Maison',?,?,?)",
                    app.name(), binding.principal(), binding.bindingId());
        }
        return prepare(1, null, FIRST, null);
    }

    private Report report(String id, Application app, long sequence, Delivery state) {
        long now = db.queryForObject("SELECT UNIX_TIMESTAMP()", Long.class);
        return new Report(new Ready(SCOPE, app, id), sequence, FIRST, state, now, now + 600);
    }

    private void recordAll(String id) {
        for (var app : Application.values()) {
            assertEquals(Outcome.RECORDED, deliveries(workload(app)).receive(report(id, app, 1, Delivery.READY)));
        }
    }

    @Test void deliveryRequiresCurrentTransportAssignmentAndAnExactPreparedRelease() {
        String id = provisionDeliveries();
        var payment = report(id, Application.PAYMENT, 1, Delivery.READY);
        for (var caller : Arrays.asList(null, workload(Application.COMMERCE),
                new Workload("service/payment", "assignment-PAYMENT"),
                new Workload("service/PAYMENT", "retired-assignment"))) {
            rejected(DcErrorCode.FORBIDDEN, () -> deliveries(caller).receive(payment));
        }
        var receiver = deliveries(workload(Application.PAYMENT));
        rejected(DcErrorCode.FORBIDDEN, () -> receiver.receive(
                report("0".repeat(64), Application.PAYMENT, 1, Delivery.READY)));
        rejected(DcErrorCode.FORBIDDEN, () -> receiver.receive(new Report(
                new Ready(OTHER, Application.PAYMENT, id), 1, FIRST, Delivery.READY, 1, 2)));
        assertThrows(IllegalStateException.class, () -> receiver.lockReadiness(payment.target()));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM config_release_deliveries", Integer.class));
    }

    @Test void concurrentIdenticalReportsPersistOnceAndSurviveRestart() throws Exception {
        String id = provisionDeliveries();
        var payment = report(id, Application.PAYMENT, 1, Delivery.READY);
        var start = new CyclicBarrier(2);
        Callable<Outcome> submit = () -> {
            start.await(10, TimeUnit.SECONDS);
            return deliveries(workload(Application.PAYMENT)).receive(payment);
        };
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(submit);
            var second = pool.submit(submit);
            assertEquals(Set.of(Outcome.RECORDED, Outcome.DUPLICATE),
                    Set.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)));
        } finally {
            pool.shutdownNow();
        }
        rejected(DcErrorCode.CONFLICT, () -> durableService().activate("publisher", 1, id));
        for (var app : List.of(Application.COMMERCE, Application.INTEGRATION)) {
            deliveries(workload(app)).receive(report(id, app, 1, Delivery.READY));
        }
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM config_release_deliveries", Integer.class));
        assertEquals(id, durableService().activate("publisher", 1, id));
        assertEquals(id, durableService().activate("publisher", 1, id));
        assertEquals(1, receipts());
    }

    @Test void conflictingSequenceFailureAndRevocationCannotLeaveAUsableReadyReport() {
        String id = provisionDeliveries();
        recordAll(id);
        var app = Application.PAYMENT;
        var receiver = deliveries(workload(app));
        assertEquals(Outcome.DISPUTED, receiver.receive(report(id, app, 1, Delivery.FAILED)));
        rejected(DcErrorCode.CONFLICT, () -> durableService().activate("publisher", 1, id));
        assertEquals(Outcome.RECORDED, receiver.receive(report(id, app, 3, Delivery.FAILED)));
        assertEquals(Outcome.STALE, receiver.receive(report(id, app, 2, Delivery.READY)));
        rejected(DcErrorCode.CONFLICT, () -> durableService().activate("publisher", 1, id));
        assertEquals(Outcome.RECORDED, receiver.receive(report(id, app, 4, Delivery.READY)));
        assertEquals(Outcome.RECORDED, receiver.receive(report(id, app, 5, Delivery.REVOKED)));
        assertEquals(Outcome.STALE, receiver.receive(report(id, app, 6, Delivery.READY)));
        rejected(DcErrorCode.CONFLICT, () -> durableService().activate("publisher", 1, id));
        assertNull(head());
        assertEquals(0, receipts());
    }

    @Test void delayedRevocationCannotBeOutrunByANewerReadySequence() {
        String id = provisionDeliveries();
        recordAll(id);
        var app = Application.COMMERCE;
        var receiver = deliveries(workload(app));
        var revoked = report(id, app, 2, Delivery.REVOKED);
        assertEquals(Outcome.RECORDED, receiver.receive(report(id, app, 3, Delivery.READY)));
        assertEquals(Outcome.RECORDED, receiver.receive(revoked));
        assertEquals(Outcome.DUPLICATE, receiver.receive(revoked));
        assertEquals(Outcome.STALE, receiver.receive(report(id, app, 4, Delivery.READY)));
        rejected(DcErrorCode.CONFLICT, () -> durableService().activate("publisher", 1, id));
        assertNull(head());
        assertEquals(0, receipts());
    }

    @Test void readinessHoldsTheAuthenticatedBindingUntilCommit() {
        String id = provisionDeliveries();
        recordAll(id);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        var pool = Executors.newSingleThreadExecutor();
        try {
            tx.executeWithoutResult(status -> {
                var expected = new Ready(SCOPE, Application.PAYMENT, id);
                assertEquals(1, deliveries(null).lockReadiness(expected).size());
                var result = pool.submit(() -> tx.execute(other -> {
                    var blocked = assertThrows(DataAccessException.class, () -> db.queryForList("""
                            SELECT binding_id FROM config_release_workloads
                            WHERE tenant_id='T1' AND maison_id='Maison' AND application='PAYMENT' FOR UPDATE NOWAIT
                            """));
                    return ((java.sql.SQLException) blocked.getMostSpecificCause()).getErrorCode();
                }));
                assertEquals(3572, assertDoesNotThrow(() -> result.get(10, TimeUnit.SECONDS)));
            });
            assertEquals(1, db.update("DELETE FROM config_release_workloads WHERE application='PAYMENT'"));
            rejected(DcErrorCode.CONFLICT, () -> durableService().activate("publisher", 1, id));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void rotationRequiresFreshEvidenceEvenWhenTheWorkloadNameIsReused() {
        String id = provisionDeliveries();
        recordAll(id);
        var app = Application.INTEGRATION;
        var old = workload(app);
        db.update("UPDATE config_release_workloads SET binding_id='new-binding' WHERE application='INTEGRATION'");
        rejected(DcErrorCode.CONFLICT, () -> durableService().activate("publisher", 1, id));
        rejected(DcErrorCode.FORBIDDEN, () -> deliveries(old).receive(report(id, app, 2, Delivery.READY)));
        deliveries(new Workload(old.principal(), "new-binding")).receive(report(id, app, 1, Delivery.READY));
        assertEquals(id, durableService().activate("publisher", 1, id));
    }

    @Test void durableReportsAreRecheckedForExpiryAndComponentMatchAtActivation() {
        String id = provisionDeliveries();
        recordAll(id);
        var receiver = deliveries(workload(Application.COMMERCE));
        var next = report(id, Application.COMMERCE, 2, Delivery.READY);
        receiver.receive(new Report(next.target(), 2, SECOND, Delivery.READY,
                next.issuedAtEpochSecond(), next.expiresAtEpochSecond()));
        rejected(DcErrorCode.CONFLICT, () -> durableService().activate("publisher", 1, id));
        receiver.receive(new Report(next.target(), 3, FIRST, Delivery.READY, 1, 2));
        rejected(DcErrorCode.CONFLICT, () -> durableService().activate("publisher", 1, id));
        assertNull(head());
        assertEquals(0, receipts());
    }

    @Test void deliveryRevocationWinsWhenItOwnsTheHeadBeforeActivation() throws Exception {
        String id = provisionDeliveries();
        recordAll(id);
        var entered = new CountDownLatch(1);
        afterPublisher = entered::countDown;
        var pool = Executors.newSingleThreadExecutor();
        try {
            var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
            var result = tx.execute(status -> {
                deliveries(workload(Application.PAYMENT)).receive(report(id, Application.PAYMENT, 2, Delivery.REVOKED));
                var activation = pool.submit(() -> rejected(DcErrorCode.CONFLICT,
                        () -> durableService().activate("publisher", 1, id)));
                assertTrue(assertDoesNotThrow(() -> entered.await(10, TimeUnit.SECONDS)));
                return activation;
            });
            result.get(15, TimeUnit.SECONDS);
            assertNull(head());
            assertEquals(0, receipts());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void reviewRequiresExistingWritableTransactionAndProvisionedWorkspace() {
        assertThrows(IllegalStateException.class, () -> service.lockReviewBaseline(SCOPE));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        tx.setReadOnly(true);
        tx.executeWithoutResult(status ->
                assertThrows(IllegalStateException.class, () -> service.lockReviewBaseline(SCOPE)));
        tx.setReadOnly(false);
        tx.executeWithoutResult(status -> {
            rejected(DcErrorCode.FORBIDDEN, () -> service.lockReviewBaseline(null));
            rejected(DcErrorCode.FORBIDDEN, () -> service.lockReviewBaseline(new Workspace("T2", "Maison")));
            assertEquals(INITIAL_BASELINE, service.lockReviewBaseline(SCOPE));
        });
    }

    @Test void reviewHoldsTheHeadUntilCommitAndReadsOnlyTheActivatedWorkspaceVersion() {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        var pool = Executors.newSingleThreadExecutor();
        try {
            tx.executeWithoutResult(status -> {
                assertEquals(INITIAL_BASELINE, service.lockReviewBaseline(SCOPE));
                // A different connection must observe a real row lock, without relying on timing.
                var blocked = pool.submit(() -> tx.execute(other -> {
                    var failure = assertThrows(DataAccessException.class, () -> db.queryForList("""
                            SELECT active_id FROM config_release_heads
                            WHERE tenant_id='T1' AND maison_id='Maison' FOR UPDATE NOWAIT
                            """));
                    return ((java.sql.SQLException) failure.getMostSpecificCause()).getErrorCode();
                }));
                assertEquals(3572, assertDoesNotThrow(() -> blocked.get(10, TimeUnit.SECONDS)));
            });
            assertEquals(id, service.activate("publisher", 1, id));
            tx.executeWithoutResult(status -> {
                com.deepcommerce.configuration.application.service.ReviewBaseline baseline = restart();
                assertEquals(id, baseline.lockReviewBaseline(SCOPE.tenant(), SCOPE.maison()));
                assertEquals(id, restart().lockReviewBaseline(SCOPE));
                assertEquals(INITIAL_BASELINE, service.lockReviewBaseline(OTHER));
            });
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void reviewRejectsUnreceiptedAndClearedHeads() {
        String id = prepare(1, null, FIRST, null);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        db.update("UPDATE config_release_heads SET active_id=? WHERE maison_id='Maison'", id);
        tx.executeWithoutResult(status -> rejected(DcErrorCode.CONFLICT, () -> service.lockReviewBaseline(SCOPE)));
        db.update("UPDATE config_release_heads SET active_id=NULL WHERE maison_id='Maison'");
        ready(id);
        service.activate("publisher", 1, id);
        db.update("UPDATE config_release_heads SET active_id=NULL WHERE maison_id='Maison'");
        tx.executeWithoutResult(status -> rejected(DcErrorCode.CONFLICT, () -> service.lockReviewBaseline(SCOPE)));
    }

    @Test void missingFailedStaleOrForeignReadinessKeepsPreviousVersionIntact() {
        String first = prepare(1, null, FIRST, null);
        assertNull(head());
        ready(first);
        service.activate("publisher", 1, first);
        String next = prepare(2, first, SECOND, null);
        rejected(DcErrorCode.CONFLICT, () -> service.activate("publisher", 2, next));
        for (var wrong : List.of(new Ready(OTHER, Application.PAYMENT, next),
                new Ready(SCOPE, Application.PAYMENT, first), new Ready(SCOPE, Application.COMMERCE, first))) {
            ready(next);
            db.update("DELETE FROM fixture_delivery WHERE lookup_id=? AND slot='PAYMENT'", next);
            delivery(next, Application.PAYMENT, wrong);
            rejected(DcErrorCode.CONFLICT, () -> service.activate("publisher", 2, next));
            assertEquals(first, head());
        }
        assertEquals(1, receipts());
    }

    @Test void onlyOneCurrentAuthenticatedReceiptPerApplicationCanActivate() {
        String id = prepare(1, null, FIRST, null);
        for (var change : List.of("verified_app='COMMERCE'", "claimed_app='INTEGRATION'",
                "state='FAILED'", "state='REVOKED'", "issued=UNIX_TIMESTAMP()+300",
                "expires=UNIX_TIMESTAMP()", "issued=0", "configuration=REPEAT('9',64)",
                "rules_digest=REPEAT('9',64)", "workflow=REPEAT('9',64)", "connector=REPEAT('9',64)")) {
            ready(id);
            assertEquals(1, db.update("UPDATE fixture_delivery SET " + change + " WHERE slot='PAYMENT'"));
            rejected(DcErrorCode.CONFLICT, () -> restart().activate("publisher", 1, id));
            assertNull(head());
            assertEquals(0, receipts());
        }
        ready(id);
        delivery(id, Application.PAYMENT, new Ready(SCOPE, Application.PAYMENT, id));
        rejected(DcErrorCode.CONFLICT, () -> service.activate("publisher", 1, id));
        assertNull(head());
        assertEquals(0, receipts());
    }

    @Test void expiryDuringReadinessLocksIsCheckedAtHeadUpdate() {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        db.update("UPDATE fixture_delivery SET expires=UNIX_TIMESTAMP()+2 WHERE slot='COMMERCE'");
        var order = new ArrayList<Application>();
        afterRead = app -> {
            order.add(app);
            if (app == Application.INTEGRATION) {
                assertEquals(0, db.queryForObject("SELECT SLEEP(2.1)", Integer.class));
            }
        };
        rejected(DcErrorCode.CONFLICT, () -> service.activate("publisher", 1, id));
        assertEquals(List.of(Application.COMMERCE, Application.PAYMENT, Application.INTEGRATION), order);
        assertNull(head());
        assertEquals(0, receipts());
    }

    private void revokePayment(String id) {
        db.queryForObject("""
                SELECT active_id FROM config_release_heads WHERE tenant_id='T1' AND maison_id='Maison' FOR UPDATE
                """, String.class);
        assertEquals(1, db.update("""
                UPDATE fixture_delivery SET state='REVOKED' WHERE lookup_id=? AND slot='PAYMENT'
                """, id));
    }

    @Test void revocationHoldingHeadBeforeActivationWins() throws Exception {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        var entered = new CountDownLatch(1);
        afterPublisher = entered::countDown;
        var pool = Executors.newSingleThreadExecutor();
        var tx = new org.springframework.transaction.support.TransactionTemplate(new DataSourceTransactionManager(source));
        try {
            var attempt = tx.execute(status -> {
                revokePayment(id);
                var pending = pool.submit(() -> rejected(DcErrorCode.CONFLICT,
                        () -> restart().activate("publisher", 1, id)));
                assertTrue(assertDoesNotThrow(() -> entered.await(10, TimeUnit.SECONDS)));
                return pending;
            });
            attempt.get(15, TimeUnit.SECONDS);
            assertNull(head());
            assertEquals(0, receipts());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void committedActivationRemainsIdempotentAfterConcurrentRevocation() throws Exception {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        var tx = new org.springframework.transaction.support.TransactionTemplate(new DataSourceTransactionManager(source));
        var pool = Executors.newSingleThreadExecutor();
        var entered = new CountDownLatch(1);
        try {
            var revocation = tx.execute(status -> {
                assertEquals(id, service.activate("publisher", 1, id));
                var pending = pool.submit(() -> tx.executeWithoutResult(other -> {
                    entered.countDown();
                    revokePayment(id);
                }));
                assertTrue(assertDoesNotThrow(() -> entered.await(10, TimeUnit.SECONDS)));
                return pending;
            });
            revocation.get(15, TimeUnit.SECONDS);
            assertEquals("REVOKED", db.queryForObject(
                    "SELECT state FROM fixture_delivery WHERE slot='PAYMENT'", String.class));
            assertEquals(id, restart().activate("publisher", 1, id));
            assertEquals(id, head());
            assertEquals(1, receipts());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void missingPublicationCheckCannotConstructAReleaseService() {
        assertThrows(NullPointerException.class, () -> new ReleaseActivationService(
                db, new DataSourceTransactionManager(source), authority, null));
    }

    @Test void revokedApprovalBlocksActivationEvenWhenManifestAndReadinessAreUnchanged() {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        var revoked = new ReleaseActivationService(db, new DataSourceTransactionManager(source), authority,
                (credential, publication) -> { throw new DcException(DcErrorCode.FORBIDDEN); });
        rejected(DcErrorCode.FORBIDDEN, () -> revoked.activate("publisher", 1, id));
        assertNull(head());
        assertEquals(0, receipts());
        assertEquals(id, service.activate("publisher", 1, id));
        assertEquals(id, revoked.activate("publisher", 1, id));
        assertEquals(1, receipts());
    }

    @Test void operationGrantAloneCannotPrepareOrReuseAnExistingPreparation() {
        var manifest = new ReleaseManifest(SCOPE, null, 1, 1, "APR1", "a".repeat(64),
                "e".repeat(64), "f".repeat(64), FIRST, null);
        approvals.put(1L, manifest);
        rejected(DcErrorCode.FORBIDDEN, () -> service.prepare("prepare-only", 1, "APR1"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM config_releases", Integer.class));
        String id = service.prepare("publisher", 1, "APR1");
        rejected(DcErrorCode.FORBIDDEN, () -> service.prepare("switched", 1, "APR1"));
        assertEquals(id, service.prepare("publisher", 1, "APR1"));
    }

    @Test void switchedPublisherCannotActivateEvenWithAllReadinessReceipts() {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        rejected(DcErrorCode.FORBIDDEN, () -> service.activate("switched", 1, id));
        assertNull(head());
        assertEquals(0, receipts());
        assertEquals(id, service.activate("publisher", 1, id));
    }

    @Test void malformedSubjectCannotReadAnExistingReceipt() {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        service.activate("publisher", 1, id);
        rejected(DcErrorCode.FORBIDDEN, () -> service.activate("malformed", 1, id));
        assertEquals(1, receipts());
    }

    @Test void activationRequiresLiveApprovalAndExactPublisherEvenOnRetry() {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        rejected(DcErrorCode.FORBIDDEN, () -> service.activate("other", 1, id));
        rejected(DcErrorCode.FORBIDDEN, () -> service.activate("publisher", 2, id));
        rejected(DcErrorCode.FORBIDDEN, () -> service.prepare("other", 1, "APR1"));
        rejected(DcErrorCode.FORBIDDEN, () -> service.prepare("publisher", 1, "APR2"));
        var original = approvals.remove(1L);
        rejected(DcErrorCode.FORBIDDEN, () -> service.activate("publisher", 1, id));
        approvals.put(1L, original);
        assertEquals(id, service.activate("publisher", 1, id));
        rejected(DcErrorCode.FORBIDDEN, () -> service.activate("prepare-only", 1, id));
        rejected(DcErrorCode.FORBIDDEN, () -> service.activate("other", 1, id));
        assertEquals(1, receipts());
    }

    @Test void revokedReadinessAndChangedApprovedContentCannotActivatePreparedBytes() {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        db.update("UPDATE fixture_delivery SET state='REVOKED' WHERE lookup_id=?", id);
        rejected(DcErrorCode.CONFLICT, () -> service.activate("publisher", 1, id));
        ready(id);
        var prior = approvals.get(1L);
        approvals.put(1L, new ReleaseManifest(SCOPE, null, 1, 2, "APR1", "1".repeat(64),
                prior.validationSha256(), prior.groupRevision(), SECOND, null));
        rejected(DcErrorCode.CONFLICT, () -> service.activate("publisher", 1, id));
        assertNull(head());
        assertEquals(0, receipts());
        assertArrayEquals(prior.encode(), db.queryForObject(
                "SELECT manifest FROM config_releases WHERE release_id=?", byte[].class, id));
    }

    @Test void mismatchedTransactionManagerCannotAutocommitReleaseChanges() {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        var unrelated = new DriverManagerDataSource(source.getUrl(), source.getUsername(), source.getPassword());
        var miswired = new ReleaseActivationService(db, new DataSourceTransactionManager(unrelated), authority, this::checkPublication);
        assertThrows(IllegalStateException.class, () -> miswired.activate("publisher", 1, id));
        assertNull(head());
        assertEquals(0, receipts());
    }

    @Test void synchronizedAutoCommitConnectionCannotAdvanceHeadWithoutReceipt() {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        db.execute("ALTER TABLE config_release_activations ADD CONSTRAINT fault CHECK (activated_by <> 'employee')");
        var unrelated = new DriverManagerDataSource(source.getUrl(), source.getUsername(), source.getPassword());
        var manager = new DataSourceTransactionManager(unrelated);
        var miswired = new ReleaseActivationService(db, manager, authority, this::checkPublication);
        var outer = new org.springframework.transaction.support.TransactionTemplate(manager);
        var failure = assertThrows(RuntimeException.class, () -> outer.executeWithoutResult(status -> {
            // An earlier query synchronizes this connection without enlisting it in the transaction.
            assertNull(head());
            assertTrue(org.springframework.transaction.support.TransactionSynchronizationManager.hasResource(source));
            miswired.activate("publisher", 1, id);
        }));
        assertNull(head());
        assertEquals(0, receipts());
        assertInstanceOf(IllegalStateException.class, failure);
        db.execute("ALTER TABLE config_release_activations DROP CHECK fault");
        assertEquals(id, restart().activate("publisher", 1, id));
        assertEquals(id, head());
        assertEquals(1, receipts());
    }

    @Test void synchronizedManualCommitDataSourceCannotReportActivationWithoutCommit() {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        var own = source;
        var secondary = new DriverManagerDataSource(own.getUrl(), own.getUsername(), own.getPassword()) {
            @Override public java.sql.Connection getConnection() throws java.sql.SQLException {
                var connection = super.getConnection();
                connection.setAutoCommit(false);
                return connection;
            }
        };
        var other = new JdbcTemplate(secondary);
        var manager = new DataSourceTransactionManager(source);
        var wrong = new ReleaseActivationService(other, manager, authority, this::checkPublication);
        var outer = new org.springframework.transaction.support.TransactionTemplate(manager);
        assertThrows(IllegalStateException.class, () -> outer.executeWithoutResult(status -> {
            other.queryForObject("SELECT 1", Integer.class);
            wrong.activate("publisher", 1, id);
        }));
        assertNull(head());
        assertEquals(0, receipts());
        assertEquals(id, service.activate("publisher", 1, id));
        assertEquals(id, head());
        assertEquals(1, receipts());
    }

    @Test void receiptFailureRollsBackThePointerAndAllowsExactRetry() {
        String id = prepare(1, null, FIRST, null);
        ready(id);
        db.execute("ALTER TABLE config_release_activations ADD CONSTRAINT fault CHECK (activated_by <> 'employee')");
        assertThrows(DataAccessException.class, () -> service.activate("publisher", 1, id));
        assertNull(head());
        assertEquals(0, receipts());
        db.execute("ALTER TABLE config_release_activations DROP CHECK fault");
        assertEquals(id, restart().activate("publisher", 1, id));
        assertEquals(1, receipts());
    }

    @Test void rollbackRequiresPriorActivationAndFreshGroupValidationAndCreatesANewVersion() {
        String first = prepare(1, null, FIRST, null);
        String unactivated = prepare(2, null, SECOND, null);
        ready(first);
        service.activate("publisher", 1, first);
        String second = prepare(3, first, SECOND, null);
        ready(second);
        service.activate("publisher", 3, second);
        rejected(DcErrorCode.CONFLICT, () -> prepare(4, second, SECOND, unactivated));
        rejected(DcErrorCode.CONFLICT, () -> prepare(5, second, SECOND, first));
        String rollback = prepare(6, second, FIRST, first);
        ready(rollback);
        var original = approvals.get(6L);
        approvals.put(6L, new ReleaseManifest(SCOPE, second, 6, 1, "APR6", original.contentSha256(),
                original.validationSha256(), "0".repeat(64), FIRST, first));
        rejected(DcErrorCode.CONFLICT, () -> service.activate("publisher", 6, rollback));
        assertEquals(second, head());
        approvals.put(6L, original);
        assertNotEquals(first, rollback);
        assertEquals(rollback, service.activate("publisher", 6, rollback));
        assertEquals(first, restart().activate("publisher", 1, first));
        assertEquals(rollback, head());
        assertEquals(3, receipts());
    }

    @Test void rollbackRechecksHistoricalReceiptBeforeSwitchingTheHead() {
        String first = prepare(1, null, FIRST, null);
        ready(first);
        service.activate("publisher", 1, first);
        String second = prepare(2, first, SECOND, null);
        ready(second);
        service.activate("publisher", 2, second);
        String rollback = prepare(3, second, FIRST, first);
        ready(rollback);
        assertEquals(1, db.update("DELETE FROM config_release_activations WHERE release_id=?", first));
        rejected(DcErrorCode.CONFLICT, () -> restart().activate("publisher", 3, rollback));
        assertEquals(second, head());
        assertEquals(1, receipts());
    }

    @Test void preparedBytesAloneCannotServeAsTheActiveBaseline() {
        String first = prepare(1, null, FIRST, null);
        assertEquals(1, db.update("UPDATE config_release_heads SET active_id=? WHERE maison_id='Maison'", first));
        rejected(DcErrorCode.CONFLICT, () -> prepare(2, first, SECOND, null));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM config_releases", Integer.class));
        assertEquals(0, receipts());
    }

    @Test void receiptWithWrongPredecessorCannotProveAnIdempotentRetry() {
        String first = prepare(1, null, FIRST, null);
        ready(first);
        service.activate("publisher", 1, first);
        String second = prepare(2, first, SECOND, null);
        ready(second);
        service.activate("publisher", 2, second);
        String third = prepare(3, second, FIRST, null);
        ready(third);
        service.activate("publisher", 3, third);
        assertEquals(1, db.update("UPDATE config_release_activations SET previous_id=NULL WHERE release_id=?", second));
        rejected(DcErrorCode.CONFLICT, () -> restart().activate("publisher", 2, second));
        assertEquals(third, head());
        assertEquals(3, receipts());
    }

    @Test void clearedHeadCannotRestartAnAlreadyActivatedWorkspace() {
        String first = prepare(1, null, FIRST, null);
        ready(first);
        service.activate("publisher", 1, first);
        assertEquals(1, db.update("UPDATE config_release_heads SET active_id=NULL WHERE maison_id='Maison'"));
        rejected(DcErrorCode.CONFLICT, () -> prepare(2, null, SECOND, null));
        assertNull(head());
        assertEquals(1, receipts());
    }

    @Test void rewoundHeadCannotForkFromASupersededRelease() {
        String first = prepare(1, null, FIRST, null);
        ready(first);
        service.activate("publisher", 1, first);
        String second = prepare(2, first, SECOND, null);
        String stale = prepare(3, first, FIRST, null);
        ready(second);
        ready(stale);
        service.activate("publisher", 2, second);
        assertEquals(1, db.update("UPDATE config_release_heads SET active_id=? WHERE maison_id='Maison'", first));
        rejected(DcErrorCode.CONFLICT, () -> restart().activate("publisher", 3, stale));
        assertEquals(first, head());
        assertEquals(2, receipts());
    }

    @Test void competingReleasesHaveOneWinnerAndDuplicateActivationHasOneReceipt() throws Exception {
        String left = prepare(1, null, FIRST, null);
        assertEquals(left, service.prepare("publisher", 1, "APR1"));
        String right = prepare(2, null, SECOND, null);
        ready(left);
        ready(right);
        var pool = Executors.newFixedThreadPool(8);
        var barrier = new CyclicBarrier(8);
        try {
            var calls = new ArrayList<Future<String>>();
            for (int i = 0; i < 8; i++) {
                int draft = i % 2 + 1;
                calls.add(pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try {
                        return restart().activate("publisher", draft, draft == 1 ? left : right);
                    } catch (DcException failure) {
                        return failure.getErrorCode().name();
                    }
                }));
            }
            var outcomes = new ArrayList<String>();
            for (var call : calls) outcomes.add(call.get(20, TimeUnit.SECONDS));
            assertTrue(Set.of(left, right).contains(head()));
            assertEquals(4, Collections.frequency(outcomes, head()));
            assertEquals(4, Collections.frequency(outcomes, "CONFLICT"));
            assertEquals(1, receipts());
            assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM config_releases", Integer.class));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void unknownWorkspaceAndCorruptManifestCannotBecomeAnInitialRelease() {
        db.update("DELETE FROM config_release_heads WHERE maison_id='Maison'");
        rejected(DcErrorCode.FORBIDDEN, () -> prepare(1, null, FIRST, null));
        db.update("INSERT INTO config_release_heads VALUES ('T1','Maison',NULL)");
        String id = prepare(1, null, FIRST, null);
        ready(id);
        assertThrows(DataAccessException.class, () ->
                db.update("UPDATE config_releases SET manifest=? WHERE release_id=?", new byte[]{1,2}, id));
        // Simulate storage corruption despite the database constraint to exercise the independent read check.
        db.execute("ALTER TABLE config_releases DROP CHECK chk_config_release_digest");
        db.update("UPDATE config_releases SET manifest=? WHERE release_id=?", new byte[]{1,2}, id);
        assertThrows(IllegalStateException.class, () -> service.activate("publisher", 1, id));
        assertNull(head());
        assertEquals(0, receipts());
    }
}
