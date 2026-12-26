package com.deepcommerce.configuration.application.release;

import com.deepcommerce.common.persistence.release.ReleaseTransaction;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import com.deepcommerce.platform.release.ReleaseManifest;
import com.deepcommerce.platform.release.ReleaseManifest.Components;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Management-local delivery evidence. No automatic registration or public receipt endpoint. */
public final class JdbcReleaseAuthority implements ReleaseAuthority {
    /** Resolve the authenticated workload and assignment epoch from trusted transport context only. */
    @FunctionalInterface
    public interface WorkloadIdentity {
        Optional<Workload> current();
    }

    public record Workload(String principal, String bindingId) {
        public Workload {
            if (principal == null || principal.isBlank() || !principal.equals(principal.strip())
                    || principal.length() > 255 || principal.contains("*")
                    || principal.codePoints().anyMatch(c -> Character.isISOControl(c)
                        || Character.getType(c) == Character.SURROGATE)
                    || !ScopeIdentifier.isExact(bindingId)) {
                throw new IllegalArgumentException("Invalid workload assignment");
            }
        }
    }

    /** Sequence is monotonic for one workspace, release, application and assignment epoch. */
    public record Report(Ready target, long sequence, Components installed, Delivery state,
                         long issuedAtEpochSecond, long expiresAtEpochSecond) {
        public Report {
            Objects.requireNonNull(target.workspace());
            Objects.requireNonNull(target.application());
            ReleaseManifest.digest(target.releaseId());
            Objects.requireNonNull(installed);
            Objects.requireNonNull(state);
            if (sequence <= 0 || issuedAtEpochSecond <= 0
                    || (state == Delivery.READY && expiresAtEpochSecond <= issuedAtEpochSecond)) {
                throw new IllegalArgumentException("Invalid delivery report");
            }
        }
    }

    public enum Outcome { RECORDED, DUPLICATE, STALE, DISPUTED }

    private final JdbcTemplate db;
    private final TransactionTemplate transactions;
    private final ReleaseAuthorization authorization;
    private final WorkloadIdentity identity;

    public JdbcReleaseAuthority(JdbcTemplate db, PlatformTransactionManager manager,
                                ReleaseAuthorization authorization, WorkloadIdentity identity) {
        this.db = Objects.requireNonNull(db);
        this.transactions = new TransactionTemplate(Objects.requireNonNull(manager));
        this.authorization = Objects.requireNonNull(authorization);
        this.identity = Objects.requireNonNull(identity);
    }

    @Override public Optional<Publisher> lockPublisher(String credential, long draftId, Operation operation) {
        return authorization.lockPublisher(credential, draftId, operation);
    }

    @Override public Optional<ReleaseManifest> lockApproved(String credential, long draftId, String approval) {
        return authorization.lockApproved(credential, draftId, approval);
    }

    public Outcome receive(Report report) {
        var caller = identity.current().orElseThrow(JdbcReleaseAuthority::denied);
        return transactions.execute(status -> {
            ReleaseTransaction.requireWritable(transactions.getTransactionManager(), db);
            var target = report.target();
            var scope = target.workspace();
            var heads = db.queryForList("""
                    SELECT 1 FROM config_release_heads WHERE tenant_id=? AND maison_id=? FOR UPDATE
                    """, Integer.class, scope.tenant(), scope.maison());
            if (heads.size() != 1) throw denied();
            var binding = lockBinding(target).orElseThrow(JdbcReleaseAuthority::denied);
            if (!binding.workload().equals(caller)) throw denied();
            var releases = db.queryForList("""
                    SELECT 1 FROM config_releases WHERE tenant_id=? AND maison_id=? AND release_id=? FOR SHARE
                    """, Integer.class, scope.tenant(), scope.maison(), target.releaseId());
            if (releases.size() != 1) throw denied();

            var current = latest(target, binding);
            if (current.contains(report)) return Outcome.DUPLICATE;
            // Revocation is terminal for this binding, even if a later sequence arrived first.
            if (current.stream().anyMatch(r -> r.state() == Delivery.REVOKED)) return Outcome.STALE;
            if (report.state() != Delivery.REVOKED && !current.isEmpty()
                    && current.get(0).sequence() > report.sequence()) return Outcome.STALE;
            boolean disputed = !current.isEmpty() && current.get(0).sequence() == report.sequence();
            if (disputed && current.size() > 1 && report.state() != Delivery.REVOKED) return Outcome.DISPUTED;
            var parts = report.installed();
            db.update("""
                    INSERT INTO config_release_deliveries
                    (tenant_id, maison_id, release_id, application, binding_id, principal, report_sequence,
                     delivery_state, configuration_sha, rules_sha, workflow_sha, connector_sha, issued_at_sec, expires_at_sec)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """, scope.tenant(), scope.maison(), target.releaseId(), binding.application().name(),
                    caller.bindingId(), caller.principal(), report.sequence(), report.state().name(),
                    parts.configuration(), parts.rules(), parts.workflow(), parts.connectorCompatibility(),
                    report.issuedAtEpochSecond(), report.expiresAtEpochSecond());
            // Commit conflicting evidence. Throwing here would roll back the denial.
            return disputed ? Outcome.DISPUTED : Outcome.RECORDED;
        });
    }

    @Override public List<Acknowledgement> lockReadiness(Ready expected) {
        ReleaseTransaction.requireWritable(transactions.getTransactionManager(), db);
        var binding = lockBinding(expected);
        if (binding.isEmpty()) return List.of();
        var active = binding.get();
        return latest(expected, active).stream().map(r -> new Acknowledgement(r.target(), active.application(),
                r.installed(), r.state(), r.issuedAtEpochSecond(), r.expiresAtEpochSecond())).toList();
    }

    private record Binding(Application application, Workload workload) {}

    private Optional<Binding> lockBinding(Ready target) {
        var rows = db.query("""
                SELECT application, principal, binding_id FROM config_release_workloads
                WHERE tenant_id=? AND maison_id=? AND application=? FOR SHARE
                """, (rs, i) -> new Binding(Application.valueOf(rs.getString(1)),
                new Workload(rs.getString(2), rs.getString(3))), target.workspace().tenant(),
                target.workspace().maison(), target.application().name());
        return rows.size() == 1 ? Optional.of(rows.get(0)) : Optional.empty();
    }

    private List<Report> latest(Ready target, Binding binding) {
        // A locking read sees newly committed revocations even under MySQL REPEATABLE READ.
        var rows = db.query("""
                SELECT report_sequence, configuration_sha, rules_sha, workflow_sha, connector_sha,
                       delivery_state, issued_at_sec, expires_at_sec
                FROM config_release_deliveries
                WHERE tenant_id=? AND maison_id=? AND release_id=? AND application=? AND binding_id=? AND principal=?
                ORDER BY (delivery_state='REVOKED') DESC, report_sequence DESC, id DESC LIMIT 2 FOR UPDATE
                """, (rs, i) -> new Report(target, rs.getLong(1),
                new Components(rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)),
                Delivery.valueOf(rs.getString(6)), rs.getLong(7), rs.getLong(8)), target.workspace().tenant(),
                target.workspace().maison(), target.releaseId(), binding.application().name(),
                binding.workload().bindingId(), binding.workload().principal());
        return rows.size() == 2 && rows.get(0).sequence() != rows.get(1).sequence()
                ? List.of(rows.get(0)) : rows;
    }

    private static DcException denied() { return new DcException(DcErrorCode.FORBIDDEN); }
}
