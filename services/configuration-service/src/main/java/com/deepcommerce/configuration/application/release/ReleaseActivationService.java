package com.deepcommerce.configuration.application.release;

import com.deepcommerce.configuration.application.service.ApprovalAuthority;
import com.deepcommerce.configuration.application.service.ReviewBaseline;
import com.deepcommerce.configuration.application.service.ApprovalAuthority.Publication;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import com.deepcommerce.platform.release.ReleaseManifest;
import com.deepcommerce.configuration.application.release.ReleaseAuthority.*;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.common.persistence.release.ReleaseTransaction;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.Optional;

/** No auto-registration. The owning runtime must supply its Management transaction manager and trusted sources. */
public final class ReleaseActivationService implements ReviewBaseline {
    /** Supply ApprovalService::requirePublishable from the same Management transaction manager. */
    @FunctionalInterface
    public interface PublicationCheck {
        void requirePublishable(String credential, Publication publication);
    }

    private final PublicationCheck publications;
    private final JdbcTemplate db;
    private final TransactionTemplate transactions;
    private final ReleaseAuthority authority;

    public ReleaseActivationService(JdbcTemplate db, PlatformTransactionManager manager,
                                    ReleaseAuthority authority, PublicationCheck publications) {
        this.publications = Objects.requireNonNull(publications);
        this.db = Objects.requireNonNull(db);
        this.transactions = new TransactionTemplate(manager);
        this.authority = Objects.requireNonNull(authority);
    }

    /**
     * Internal review source only. Derive the workspace from the authorized, locked draft.
     * The caller must retain this same transaction through validation and the approval write.
     * Never start a short-lived transaction here or infer an initial release from a missing row.
     */
    @Override
    public String lockReviewBaseline(String tenant, String maison) {
        return lockReviewBaseline(new Workspace(tenant, maison));
    }

    public String lockReviewBaseline(Workspace scope) {
        ReleaseTransaction.requireWritable(transactions.getTransactionManager(), db);
        if (scope == null) throw denied();
        String head = lockHead(scope);
        return head == null ? ApprovalAuthority.INITIAL_BASELINE : head;
    }

    public String prepare(String credential, long draftId, String approval) {
        return transactions.execute(tx -> {
            var publisher = publisher(credential, draftId, Operation.PREPARE);
            var scope = publisher.workspace();
            var head = lockHead(scope);
            var manifest = approved(credential, draftId, approval, publisher);
            String id = manifest.releaseId();
            if (!Objects.equals(head, manifest.baseline())) throw conflict();
            verifyRollback(manifest);
            var existing = load(scope, id);
            if (existing.isPresent()) {
                if (!existing.get().equals(manifest)) throw conflict();
                return id;
            }
            db.update("""
                    INSERT INTO config_releases(tenant_id, maison_id, release_id, manifest, prepared_by)
                    VALUES (?,?,?,?,?)
                    """, scope.tenant(), scope.maison(), id, manifest.encode(), publisher.subject());
            return id;
        });
    }

    /** A retry returns its original receipt even after another release has superseded it. */
    public String activate(String credential, long draftId, String id) {
        ReleaseManifest.digest(id);
        return transactions.execute(tx -> {
            var publisher = publisher(credential, draftId, Operation.ACTIVATE);
            var scope = publisher.workspace();
            var head = lockHead(scope);
            var manifest = load(scope, id).orElseThrow(ReleaseActivationService::denied);
            if (manifest.draftId() != draftId) throw denied();
            if (activated(manifest)) return id;
            var current = approved(credential, draftId, manifest.approval(), publisher);
            if (!current.equals(manifest) || !Objects.equals(head, manifest.baseline())) throw conflict();
            verifyRollback(manifest);
            // Lock in declaration order. Validate the intersection at the actual CAS, after all lock waits.
            long validFrom = 0;
            long validUntil = Long.MAX_VALUE;
            for (var app : Application.values()) {
                var expected = new Ready(scope, app, id);
                var matches = authority.lockReadiness(expected);
                if (matches == null || matches.size() != 1) throw conflict();
                var receipt = matches.get(0);
                if (receipt == null || !expected.equals(receipt.target()) || receipt.authenticatedSource() != app
                        || receipt.state() != Delivery.READY || !manifest.components().equals(receipt.installed())
                        || receipt.issuedAtEpochSecond() <= 0) throw conflict();
                validFrom = Math.max(validFrom, receipt.issuedAtEpochSecond());
                validUntil = Math.min(validUntil, receipt.expiresAtEpochSecond());
            }
            int updated = db.update("""
                    UPDATE config_release_heads SET active_id=?
                    WHERE tenant_id=? AND maison_id=? AND active_id <=> ?
                      AND UNIX_TIMESTAMP() >= ? AND UNIX_TIMESTAMP() < ?
                    """, id, scope.tenant(), scope.maison(), head, validFrom, validUntil);
            if (updated != 1) throw conflict();
            db.update("""
                    INSERT INTO config_release_activations(tenant_id, maison_id, release_id, previous_id, activated_by)
                    VALUES (?,?,?,?,?)
                    """, scope.tenant(), scope.maison(), id, head, publisher.subject());
            return id;
        });
    }

    private Publisher publisher(String credential, long draftId, Operation operation) {
        ReleaseTransaction.requireWritable(transactions.getTransactionManager(), db);
        if (credential == null || credential.isBlank() || draftId <= 0) throw denied();
        var publisher = authority.lockPublisher(credential, draftId, operation).orElseThrow(ReleaseActivationService::denied);
        if (publisher.workspace() == null || !ScopeIdentifier.isExact(publisher.subject())) throw denied();
        return publisher;
    }

    private ReleaseManifest approved(String credential, long draftId, String approval, Publisher publisher) {
        var scope = publisher.workspace();
        if (approval == null || approval.isBlank()) throw denied();
        var manifest = authority.lockApproved(credential, draftId, approval).orElseThrow(ReleaseActivationService::denied);
        if (manifest.draftId() != draftId || !scope.equals(manifest.workspace()) || !approval.equals(manifest.approval())) {
            throw denied();
        }
        publications.requirePublishable(credential, new Publication(publisher.subject(), scope.tenant(),
                scope.maison(), draftId, manifest.draftVersion(), approval, manifest.contentSha256(),
                manifest.baseline(), manifest.validationSha256()));
        return manifest;
    }

    private String lockHead(Workspace scope) {
        var heads = db.query("""
                SELECT active_id FROM config_release_heads WHERE tenant_id=? AND maison_id=? FOR UPDATE
                """, (rs, row) -> rs.getString(1), scope.tenant(), scope.maison());
        if (heads.size() != 1) throw denied();
        String head = heads.get(0);
        // A rollback always creates a new release. Even a null head must have no recorded successor.
        var successors = db.queryForList("""
                SELECT release_id FROM config_release_activations
                WHERE tenant_id=? AND maison_id=? AND previous_id <=> ? LIMIT 1 FOR SHARE
                """, String.class, scope.tenant(), scope.maison(), head);
        if (!successors.isEmpty()) throw conflict();
        if (head != null) requireActivated(scope, head);
        return head;
    }

    private Optional<ReleaseManifest> load(Workspace scope, String id) {
        var rows = db.query("""
                SELECT manifest FROM config_releases WHERE tenant_id=? AND maison_id=? AND release_id=? FOR SHARE
                """, (rs, row) -> ReleaseManifest.decode(rs.getBytes(1), id), scope.tenant(), scope.maison(), id);
        if (rows.isEmpty()) return Optional.empty();
        if (rows.size() != 1 || !scope.equals(rows.get(0).workspace())) throw denied();
        return Optional.of(rows.get(0));
    }

    private void verifyRollback(ReleaseManifest manifest) {
        if (manifest.rollbackOf() == null) return;
        var prior = requireActivated(manifest.workspace(), manifest.rollbackOf());
        if (!prior.components().equals(manifest.components())) throw conflict();
    }

    private ReleaseManifest requireActivated(Workspace scope, String id) {
        var manifest = load(scope, id).orElseThrow(ReleaseActivationService::conflict);
        if (!activated(manifest)) throw conflict();
        return manifest;
    }

    // A receipt proves the transition recorded by this manifest, including a null initial baseline.
    private boolean activated(ReleaseManifest manifest) {
        var scope = manifest.workspace();
        var receipts = db.query("""
                SELECT previous_id FROM config_release_activations
                WHERE tenant_id=? AND maison_id=? AND release_id=? FOR SHARE
                """, (rs, row) -> rs.getString(1), scope.tenant(), scope.maison(), manifest.releaseId());
        if (receipts.isEmpty()) return false;
        if (receipts.size() != 1 || !Objects.equals(receipts.get(0), manifest.baseline())) throw conflict();
        return true;
    }

    private static DcException conflict() { return new DcException(DcErrorCode.CONFLICT); }
    private static DcException denied() { return new DcException(DcErrorCode.FORBIDDEN); }
}
