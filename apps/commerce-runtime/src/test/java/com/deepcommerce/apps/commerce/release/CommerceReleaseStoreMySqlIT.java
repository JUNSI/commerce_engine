package com.deepcommerce.apps.commerce.release;

import com.deepcommerce.apps.commerce.release.CommerceReleaseStore.Use;
import com.deepcommerce.platform.release.ReleaseManifest;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;
import com.deepcommerce.platform.release.ReleaseProof;
import com.deepcommerce.platform.release.ReleaseProof.Action;
import com.deepcommerce.platform.release.ReleaseProof.Audience;
import com.deepcommerce.platform.release.RuntimeSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Explicit opt-in. Disposable MySQL 8 fixture, ephemeral keys and synthetic order references only. */
class CommerceReleaseStoreMySqlIT {
    private static final Workspace WORKSPACE = new Workspace("T", "Maison");
    private static final long NOW = 1800000000;
    private JdbcTemplate db;
    private TransactionTemplate tx;
    private KeyPair key;
    private CommerceReleaseStore store;

    @BeforeEach void start() throws Exception {
        key = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        int port = Integer.parseInt(System.getenv("CE_TEST_MYSQL_PORT"));
        String url = "jdbc:mysql://127.0.0.1:" + port + "/";
        String options = "?sslMode=REQUIRED&connectTimeout=3000&socketTimeout=15000";
        String schema = "ce_it_" + UUID.randomUUID().toString().replace("-", "");
        String user = System.getenv("CE_TEST_MYSQL_USER");
        String password = System.getenv("CE_TEST_MYSQL_PASSWORD");
        new JdbcTemplate(new DriverManagerDataSource(url + options, user, password)).execute("CREATE DATABASE " + schema);
        var source = new DriverManagerDataSource(url + schema + options, user, password);
        new ResourceDatabasePopulator(new ClassPathResource("release/V45__commerce_release_snapshots.sql")).execute(source);
        db = new JdbcTemplate(source);
        db.execute("CREATE TABLE order_fixture (id BIGINT PRIMARY KEY, release_id CHAR(64) NOT NULL) ENGINE=InnoDB");
        db.update("INSERT INTO commerce_release_heads VALUES ('T','Maison',NULL),('T','maison',NULL)");
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        store = at(NOW);
    }

    private CommerceReleaseStore at(long epoch) {
        return new CommerceReleaseStore(db, tx.getTransactionManager(), id -> "authority".equals(id) ? key.getPublic() : null,
                Clock.fixed(Instant.ofEpochSecond(epoch), ZoneOffset.UTC),
                Map.of(Use.NEW_ORDER, Duration.ofMinutes(1), Use.CONTINUE_ORDER, Duration.ofMinutes(2)));
    }

    private RuntimeSnapshot bundle(long draft, String base) throws Exception {
        byte[] bytes = {(byte) draft};
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        var parts = new ReleaseManifest.Components(digest, digest, digest, digest);
        var manifest = new ReleaseManifest(WORKSPACE, base, draft, 1, "APR" + draft,
                digest, digest, digest, parts, null);
        return new RuntimeSnapshot(manifest, bytes, bytes, bytes, bytes);
    }

    private ReleaseProof proof(String id, Audience audience, Action action) throws Exception {
        var claims = new ReleaseProof.Claims("authority", audience, action, WORKSPACE, id, NOW,
                action == Action.REVOKE ? 0 : NOW + 180);
        var signature = Signature.getInstance("Ed25519");
        signature.initSign(key.getPrivate());
        signature.update(claims.signingBytes());
        return new ReleaseProof(claims, Base64.getUrlEncoder().withoutPadding().encodeToString(signature.sign()));
    }

    private String pin(CommerceReleaseStore source) {
        return tx.execute(status -> source.pinCurrent(WORKSPACE).manifest().releaseId());
    }

    @Test void pinAndWriteAreTransactionalAndLateActivationDoesNotRewriteAnOrder() throws Exception {
        var first = bundle(1, null);
        String a = store.prepare(first);
        assertThrows(IllegalStateException.class, () -> pin(store));
        var receipt = proof(a, Audience.COMMERCE, Action.ACTIVATE);
        store.activate(receipt);
        assertThrows(IllegalStateException.class, () -> store.pinCurrent(WORKSPACE));
        tx.executeWithoutResult(status -> {
            db.update("INSERT INTO order_fixture VALUES (1,?)", store.pinCurrent(WORKSPACE).manifest().releaseId());
            status.setRollbackOnly();
        });
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM order_fixture", Integer.class));
        tx.executeWithoutResult(status -> db.update("INSERT INTO order_fixture VALUES (1,?)",
                store.pinCurrent(WORKSPACE).manifest().releaseId()));
        String b = store.prepare(bundle(2, a));
        store.activate(proof(b, Audience.COMMERCE, Action.ACTIVATE));
        store.activate(receipt);
        assertEquals(b, pin(at(NOW + 1)));
        String pinned = db.queryForObject("SELECT release_id FROM order_fixture WHERE id=1", String.class);
        assertEquals(a, pinned);
        tx.executeWithoutResult(status -> assertEquals(first.manifest(), store.resume(WORKSPACE, pinned).manifest()));
        assertThrows(IllegalStateException.class, () -> tx.execute(status ->
                store.resume(new Workspace("T", "maison"), pinned)));
    }

    private TransactionTemplate unrelatedTransaction() {
        var source = (DriverManagerDataSource) db.getDataSource();
        var other = new DriverManagerDataSource(source.getUrl(), source.getUsername(), source.getPassword());
        return new TransactionTemplate(new DataSourceTransactionManager(other));
    }

    @Test void synchronizedAutoCommitConnectionCannotPinOrResumeAnOrder() throws Exception {
        String id = store.prepare(bundle(1, null));
        store.activate(proof(id, Audience.COMMERCE, Action.ACTIVATE));
        unrelatedTransaction().executeWithoutResult(status -> {
            db.queryForObject("SELECT 1", Integer.class);
            assertTrue(org.springframework.transaction.support.TransactionSynchronizationManager
                    .hasResource(db.getDataSource()));
            assertAll(
                    () -> assertThrows(IllegalStateException.class, () -> store.pinCurrent(WORKSPACE)),
                    () -> assertThrows(IllegalStateException.class, () -> store.resume(WORKSPACE, id)));
        });
        assertEquals(id, pin(store));
    }

    @Test void synchronizedAutoCommitConnectionCannotLeaveAReceiptWithoutActivation() throws Exception {
        String id = store.prepare(bundle(1, null));
        var receipt = proof(id, Audience.COMMERCE, Action.ACTIVATE);
        db.execute("ALTER TABLE commerce_release_heads ADD CONSTRAINT fault CHECK (active_id IS NULL)");
        var outer = unrelatedTransaction();
        var miswired = new CommerceReleaseStore(db, outer.getTransactionManager(), name -> key.getPublic(),
                Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC),
                Map.of(Use.NEW_ORDER, Duration.ofMinutes(1), Use.CONTINUE_ORDER, Duration.ofMinutes(2)));
        var failure = assertThrows(RuntimeException.class, () -> outer.executeWithoutResult(status -> {
            db.queryForObject("SELECT 1", Integer.class);
            miswired.activate(receipt);
        }));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM commerce_release_activations", Integer.class));
        assertInstanceOf(IllegalStateException.class, failure);
        db.execute("ALTER TABLE commerce_release_heads DROP CHECK fault");
        store.activate(receipt);
        assertEquals(id, pin(store));
    }

    @Test void cleanupOnlyManualCommitConnectionCannotSupplyAnOrderLock() throws Exception {
        String id = store.prepare(bundle(1, null));
        store.activate(proof(id, Audience.COMMERCE, Action.ACTIVATE));
        var own = (DriverManagerDataSource) db.getDataSource();
        var secondary = new DriverManagerDataSource(own.getUrl(), own.getUsername(), own.getPassword()) {
            @Override public java.sql.Connection getConnection() throws java.sql.SQLException {
                var connection = super.getConnection();
                connection.setAutoCommit(false);
                return connection;
            }
        };
        var other = new JdbcTemplate(secondary);
        var secondaryManager = new DataSourceTransactionManager(secondary);
        var secondaryStore = new CommerceReleaseStore(other, secondaryManager, name -> key.getPublic(),
                Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC),
                Map.of(Use.NEW_ORDER, Duration.ofMinutes(1), Use.CONTINUE_ORDER, Duration.ofMinutes(2)));
        tx.executeWithoutResult(status -> {
            other.queryForObject("SELECT 1", Integer.class);
            assertTrue(org.springframework.transaction.support.TransactionSynchronizationManager.hasResource(secondary));
            assertAll(
                    () -> assertThrows(IllegalStateException.class, () -> secondaryStore.pinCurrent(WORKSPACE)),
                    () -> assertThrows(IllegalStateException.class, () -> secondaryStore.resume(WORKSPACE, id)));
        });
        assertEquals(id, pin(store));
    }

    @Test void concurrentActivationMustWaitForOrderCommit() throws Exception {
        String a = store.prepare(bundle(1, null));
        store.activate(proof(a, Audience.COMMERCE, Action.ACTIVATE));
        String b = store.prepare(bundle(2, a));
        var successor = proof(b, Audience.COMMERCE, Action.ACTIVATE);
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            tx.executeWithoutResult(order -> {
                String pinned = store.pinCurrent(WORKSPACE).manifest().releaseId();
                assertEquals(a, pinned);
                var attempt = pool.submit(() -> tx.executeWithoutResult(change -> {
                    db.execute("SET SESSION innodb_lock_wait_timeout=1");
                    store.activate(successor);
                }));
                var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                        () -> attempt.get(10, java.util.concurrent.TimeUnit.SECONDS));
                var sql = assertInstanceOf(org.springframework.dao.DataAccessException.class, failure.getCause());
                assertEquals(1205, assertInstanceOf(java.sql.SQLException.class, sql.getMostSpecificCause()).getErrorCode());
                db.update("INSERT INTO order_fixture VALUES (1,?)", pinned);
            });
            store.activate(successor);
            assertEquals(b, pin(store));
            assertEquals(a, db.queryForObject("SELECT release_id FROM order_fixture WHERE id=1", String.class));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void denyWrongAudienceSignatureScopeMissingPredecessorAndCorruptBytes() throws Exception {
        var snapshot = bundle(1, null);
        String id = store.prepare(snapshot);
        var payment = proof(id, Audience.PAYMENT, Action.ACTIVATE);
        assertThrows(SecurityException.class, () -> store.activate(payment));
        var valid = proof(id, Audience.COMMERCE, Action.ACTIVATE);
        assertThrows(SecurityException.class, () -> store.activate(new ReleaseProof(valid.claims(), payment.signature())));
        var successor = proof(store.prepare(bundle(2, id)), Audience.COMMERCE, Action.ACTIVATE);
        assertThrows(IllegalStateException.class, () -> store.activate(successor));
        assertThrows(IllegalStateException.class, () -> at(NOW - 1).activate(valid));
        store.activate(valid);
        var copy = snapshot.rules();
        copy[0] = 7;
        assertNotEquals(copy[0], snapshot.rules()[0]);
        db.update("UPDATE commerce_release_snapshots SET rules_bytes=? WHERE release_id=?", copy, id);
        assertThrows(SecurityException.class, () -> pin(store));
    }

    @Test void freshnessIsOperationSpecificAndRevocationSurvivesRestartAndReordering() throws Exception {
        String a = store.prepare(bundle(1, null));
        var activation = proof(a, Audience.COMMERCE, Action.ACTIVATE);
        store.activate(activation);
        assertThrows(IllegalStateException.class, () -> pin(at(NOW + 60)));
        tx.executeWithoutResult(status -> assertEquals(a, at(NOW + 60).resume(WORKSPACE, a).manifest().releaseId()));
        assertThrows(IllegalStateException.class, () -> tx.execute(status -> at(NOW + 120).resume(WORKSPACE, a)));
        var future = bundle(2, a);
        var revoked = proof(future.manifest().releaseId(), Audience.COMMERCE, Action.REVOKE);
        store.revoke(revoked);
        store.revoke(revoked);
        assertThrows(IllegalStateException.class, () -> at(NOW + 1).prepare(future));
        store.revoke(proof(a, Audience.COMMERCE, Action.REVOKE));
        assertThrows(IllegalStateException.class, () -> pin(at(NOW + 1)));
        assertThrows(IllegalStateException.class, () -> tx.execute(status -> store.resume(WORKSPACE, a)));
        assertThrows(IllegalStateException.class, () -> store.activate(activation));
    }
}
