package com.deepcommerce.apps.commerce.release;

import com.deepcommerce.platform.release.ReleaseManifest;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;
import com.deepcommerce.platform.release.ReleaseProof;
import com.deepcommerce.platform.release.ReleaseProof.Action;
import com.deepcommerce.platform.release.ReleaseProof.Audience;
import com.deepcommerce.platform.release.RuntimeSnapshot;
import com.deepcommerce.common.persistence.release.ReleaseTransaction;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Application-owned storage. No automatic registration and no Management calls on the transaction path.
 * A caller must first authorize the full transaction tuple and derive the workspace from that grant.
 */
public final class CommerceReleaseStore {
    public enum Use { NEW_ORDER, CONTINUE_ORDER }

    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final TransactionTemplate orderTransaction;
    private final Function<String, PublicKey> trustedKeys;
    private final Clock clock;
    private final Map<Use, Duration> freshness;

    public CommerceReleaseStore(JdbcTemplate db, PlatformTransactionManager manager,
                                Function<String, PublicKey> trustedKeys, Clock clock, Map<Use, Duration> freshness) {
        this.db = Objects.requireNonNull(db);
        this.tx = new TransactionTemplate(manager);
        this.orderTransaction = new TransactionTemplate(manager);
        this.orderTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_MANDATORY);
        this.trustedKeys = Objects.requireNonNull(trustedKeys);
        this.clock = Objects.requireNonNull(clock);
        this.freshness = Map.copyOf(freshness);
        for (var use : Use.values()) {
            var limit = freshness.get(use);
            if (limit == null || limit.getSeconds() < 1) throw new IllegalArgumentException("Freshness limit required");
        }
    }

    /** Staging is not activation. Only this exact content digest can later be authorized. */
    public String prepare(RuntimeSnapshot snapshot) {
        var manifest = snapshot.manifest();
        var workspace = manifest.workspace();
        String id = manifest.releaseId();
        return tx.execute(status -> {
            lock(workspace, true);
            requireNotRevoked(workspace, id);
            if (!exists("SELECT 1 FROM commerce_release_snapshots", workspace, id)) {
                db.update("""
                        INSERT INTO commerce_release_snapshots
                        (tenant_id,maison_id,release_id,manifest,configuration_bytes,rules_bytes,workflow_bytes,connector_bytes)
                        VALUES (?,?,?,?,?,?,?,?)
                        """, workspace.tenant(), workspace.maison(), id, manifest.encode(), snapshot.configuration(),
                        snapshot.rules(), snapshot.workflow(), snapshot.connectorCompatibility());
            }
            load(workspace, id);
            return id;
        });
    }

    /** Delayed deliveries cannot replace a successor. Rollbacks are newly approved forward transitions. */
    public void activate(ReleaseProof proof) {
        var workspace = proof.claims().workspace();
        String id = proof.claims().releaseId();
        tx.executeWithoutResult(status -> {
            String head = lock(workspace, true);
            verify(proof, workspace, id, Action.ACTIVATE, Use.NEW_ORDER);
            requireNotRevoked(workspace, id);
            var snapshot = load(workspace, id);
            if (exists("SELECT 1 FROM commerce_release_activations", workspace, id)) return;
            if (!Objects.equals(snapshot.manifest().baseline(), head)) throw unavailable();
            db.update("""
                    INSERT INTO commerce_release_activations (tenant_id,maison_id,release_id,proof)
                    VALUES (?,?,?,?)
                    """, workspace.tenant(), workspace.maison(), id, proof.encode());
            if (db.update("""
                    UPDATE commerce_release_heads SET active_id=?
                    WHERE tenant_id=? AND maison_id=? AND active_id <=> ?
                    """, id, workspace.tenant(), workspace.maison(), head) != 1) throw unavailable();
        });
    }

    /** Record a signed stop even when it arrives before the related snapshot. Never rewrite a prior order. */
    public void revoke(ReleaseProof proof) {
        var workspace = proof.claims().workspace();
        String id = proof.claims().releaseId();
        tx.executeWithoutResult(status -> {
            lock(workspace, true);
            verify(proof, workspace, id, Action.REVOKE, null);
            if (!exists("SELECT 1 FROM commerce_release_revocations", workspace, id)) {
                db.update("""
                        INSERT INTO commerce_release_revocations (tenant_id,maison_id,release_id,proof)
                        VALUES (?,?,?,?)
                        """, workspace.tenant(), workspace.maison(), id, proof.encode());
            }
        });
    }

    /** Execute inside the order write transaction. Persist the returned releaseId alongside the original facts. */
    public RuntimeSnapshot pinCurrent(Workspace workspace) {
        return inOrderTransaction(workspace, null, Use.NEW_ORDER);
    }

    /** The caller supplies the immutable ID read from local order ownership, never a request parameter. */
    public RuntimeSnapshot resume(Workspace workspace, String pinnedId) {
        ReleaseManifest.digest(pinnedId);
        return inOrderTransaction(workspace, pinnedId, Use.CONTINUE_ORDER);
    }

    private RuntimeSnapshot inOrderTransaction(Workspace workspace, String pinnedId, Use use) {
        // Require this manager to join the caller's transaction. Starting a separate read transaction
        // here would release the shared lock before the order write commits.
        try {
            return orderTransaction.execute(status -> {
                String current = lock(workspace, false);
                String id = use == Use.NEW_ORDER ? current : pinnedId;
                if (id == null) throw unavailable();
                return authorized(workspace, id, use);
            });
        } catch (IllegalTransactionStateException absent) {
            throw unavailable();
        }
    }

    private RuntimeSnapshot authorized(Workspace workspace, String id, Use use) {
        requireNotRevoked(workspace, id);
        var proofs = db.queryForList("""
                SELECT proof FROM commerce_release_activations
                WHERE tenant_id=? AND maison_id=? AND release_id=? FOR SHARE
                """, byte[].class, workspace.tenant(), workspace.maison(), id);
        if (proofs.size() != 1) throw unavailable();
        verify(ReleaseProof.decode(proofs.get(0)), workspace, id, Action.ACTIVATE, use);
        return load(workspace, id);
    }

    private void verify(ReleaseProof proof, Workspace workspace, String id, Action action, Use use) {
        var claims = proof.claims();
        proof.verify(trustedKeys.apply(claims.keyId()), Audience.COMMERCE, action, workspace, id);
        long now = clock.instant().getEpochSecond();
        if (now < claims.issuedAt()) throw unavailable();
        if (action == Action.ACTIVATE && (now >= claims.expiresAt()
                || now - claims.issuedAt() >= freshness.get(use).getSeconds())) throw unavailable();
    }

    private RuntimeSnapshot load(Workspace workspace, String id) {
        var rows = db.query("""
                SELECT manifest,configuration_bytes,rules_bytes,workflow_bytes,connector_bytes
                FROM commerce_release_snapshots WHERE tenant_id=? AND maison_id=? AND release_id=? FOR SHARE
                """, (rs, i) -> new RuntimeSnapshot(ReleaseManifest.decode(rs.getBytes(1), id),
                rs.getBytes(2), rs.getBytes(3), rs.getBytes(4), rs.getBytes(5)),
                workspace.tenant(), workspace.maison(), id);
        if (rows.size() != 1 || !workspace.equals(rows.get(0).manifest().workspace())) throw unavailable();
        return rows.get(0);
    }

    private String lock(Workspace workspace, boolean exclusive) {
        ReleaseTransaction.requireWritable(tx.getTransactionManager(), db);
        var rows = db.query("SELECT active_id FROM commerce_release_heads WHERE tenant_id=? AND maison_id=? "
                + (exclusive ? "FOR UPDATE" : "FOR SHARE"), (rs, i) -> rs.getString(1),
                workspace.tenant(), workspace.maison());
        if (rows.size() != 1) throw unavailable();
        return rows.get(0);
    }

    private void requireNotRevoked(Workspace workspace, String id) {
        if (exists("SELECT 1 FROM commerce_release_revocations", workspace, id)) throw unavailable();
    }

    private boolean exists(String query, Workspace workspace, String id) {
        return !db.queryForList(query + " WHERE tenant_id=? AND maison_id=? AND release_id=? FOR SHARE",
                Integer.class, workspace.tenant(), workspace.maison(), id).isEmpty();
    }

    private static IllegalStateException unavailable() {
        return new IllegalStateException("No trusted runtime release for this operation");
    }
}
