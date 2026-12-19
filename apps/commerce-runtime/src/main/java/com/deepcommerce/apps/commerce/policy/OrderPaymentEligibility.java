package com.deepcommerce.apps.commerce.policy;

import com.deepcommerce.common.persistence.release.ReleaseTransaction;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.policy.PaymentEligibility;
import com.deepcommerce.platform.policy.PaymentEligibility.Decision;
import com.deepcommerce.platform.policy.PaymentEligibility.Facts;
import com.deepcommerce.platform.policy.PaymentEligibility.Grants;
import com.deepcommerce.platform.policy.PaymentEligibility.Route;
import com.deepcommerce.platform.release.ReleaseManifest;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;
import com.deepcommerce.platform.release.RuntimeSnapshot;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Internal Commerce order boundary. No automatic registration or PSP calls.
 * Wire pinCurrent and resume to the same CommerceReleaseStore and order transaction.
 * Persist the eligible decision's version with the original order facts before committing.
 */
public final class OrderPaymentEligibility {
    public enum Use { NEW_ORDER, CONTINUE_ORDER }

    /** Local authority output only. The scope comes from the verified operation grant. */
    public record AuthorizedSale(Use use, String reference, TransactionScope scope, Facts facts, String pinnedRelease) {}

    public interface Authority {
        /** Verify identity, operation, exact owner and reference before locking quote or original order facts. */
        Optional<AuthorizedSale> authorizeAndLock(String credential, Use use, String reference);

        /** Resolve current Group and merchant capabilities, including emergency stops, on each attempt. */
        Grants lockGrants(Route route);
    }

    private final JdbcTemplate db;
    private final TransactionTemplate orderTransaction;
    private final Authority authority;
    private final Function<Workspace, RuntimeSnapshot> pinCurrent;
    private final BiFunction<Workspace, String, RuntimeSnapshot> resume;

    public OrderPaymentEligibility(JdbcTemplate db, PlatformTransactionManager manager, Authority authority,
                                   Function<Workspace, RuntimeSnapshot> pinCurrent,
                                   BiFunction<Workspace, String, RuntimeSnapshot> resume) {
        this.db = Objects.requireNonNull(db);
        orderTransaction = new TransactionTemplate(Objects.requireNonNull(manager));
        orderTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_MANDATORY);
        this.authority = Objects.requireNonNull(authority);
        this.pinCurrent = Objects.requireNonNull(pinCurrent);
        this.resume = Objects.requireNonNull(resume);
    }

    public Decision decide(String credential, Use use, String reference) {
        try {
            return orderTransaction.execute(status -> decideLocked(credential, use, reference));
        } catch (IllegalTransactionStateException absent) {
            throw new IllegalStateException("Payment eligibility requires an existing Commerce order transaction", absent);
        }
    }

    private Decision decideLocked(String credential, Use use, String reference) {
        ReleaseTransaction.requireWritable(orderTransaction.getTransactionManager(), db);
        if (credential == null || credential.isBlank() || use == null || !ScopeIdentifier.isExact(reference)) {
            throw denied();
        }
        var sale = authority.authorizeAndLock(credential, use, reference).orElseThrow(OrderPaymentEligibility::denied);
        if (sale.use() != use || !reference.equals(sale.reference()) || sale.scope() == null || sale.facts() == null) {
            throw denied();
        }
        var scope = sale.scope();
        var route = sale.facts().route();
        var workspace = route.workspace();
        if (!workspace.tenant().equals(scope.getTenantId()) || !workspace.maison().equals(scope.getMaisonId())
                || !route.market().equals(scope.getMarketId()) || !route.sellingEntity().equals(scope.getSellingEntityId())) {
            throw denied();
        }

        RuntimeSnapshot snapshot;
        if (use == Use.NEW_ORDER) {
            if (sale.pinnedRelease() != null) throw denied();
            snapshot = pinCurrent.apply(workspace);
        } else {
            ReleaseManifest.digest(sale.pinnedRelease());
            snapshot = resume.apply(workspace, sale.pinnedRelease());
        }
        if (snapshot == null || !workspace.equals(snapshot.manifest().workspace())) throw denied();
        String version = snapshot.manifest().releaseId();
        if (use == Use.CONTINUE_ORDER && !version.equals(sale.pinnedRelease())) throw denied();
        return new PaymentEligibility(snapshot).decide(version, sale.facts(), authority.lockGrants(route));
    }

    private static DcException denied() { return new DcException(DcErrorCode.FORBIDDEN); }
}
