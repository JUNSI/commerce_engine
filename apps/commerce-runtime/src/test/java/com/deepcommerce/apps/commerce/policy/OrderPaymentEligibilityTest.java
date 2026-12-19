package com.deepcommerce.apps.commerce.policy;

import com.deepcommerce.apps.commerce.policy.OrderPaymentEligibility.*;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.policy.PaymentEligibility.*;
import com.deepcommerce.platform.release.ReleaseManifest;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;
import com.deepcommerce.platform.release.RuntimeSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

import static com.deepcommerce.apps.commerce.policy.OrderPaymentEligibility.Use.*;
import static org.junit.jupiter.api.Assertions.*;

class OrderPaymentEligibilityTest {
    private static final Workspace WORKSPACE = new Workspace("T", "M");
    private static final Route ROUTE = new Route(WORKSPACE, "FR", "seller", "WEB", "site", Sale.DIRECT,
            "merchant", "CARD", "EUR");
    private static final Facts FACTS = new Facts(ROUTE, "REGISTERED", BigDecimal.TEN);
    private static final String GROUP = "a".repeat(64);
    private static final TransactionScope SCOPE = scope("T", "M", "FR", "seller");

    private static TransactionScope scope(String tenant, String maison, String market, String seller) {
        return TransactionScope.builder().tenantId(tenant).maisonId(maison).marketId(market).sellingEntityId(seller).build();
    }

    private final org.springframework.jdbc.datasource.embedded.EmbeddedDatabase db =
            new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    private final DataSourceTransactionManager manager = new DataSourceTransactionManager(db);
    private final TransactionTemplate tx = new TransactionTemplate(manager);
    private final RuntimeSnapshot first = snapshot(WORKSPACE, true);
    private final String original = first.manifest().releaseId();
    private RuntimeSnapshot current = snapshot(WORKSPACE, false);
    private RuntimeSnapshot historical = first;
    private AuthorizedSale sale = new AuthorizedSale(NEW_ORDER, "ref", SCOPE, FACTS, null);
    private Grants grants = new Grants(GROUP, Set.of(ROUTE));
    private final List<String> calls = new ArrayList<>();
    private final OrderPaymentEligibility engine = new OrderPaymentEligibility(new JdbcTemplate(db), manager,
            new Authority() {
                public Optional<AuthorizedSale> authorizeAndLock(String credential, Use use, String reference) {
                    calls.add("authorize");
                    return "session".equals(credential) ? Optional.ofNullable(sale) : Optional.empty();
                }
                public Grants lockGrants(Route route) {
                    assertEquals(ROUTE, route);
                    calls.add("grants");
                    return grants;
                }
            }, workspace -> {
                assertEquals(WORKSPACE, workspace);
                calls.add("current");
                return current;
            }, (workspace, id) -> {
                assertEquals(WORKSPACE, workspace);
                assertEquals(original, id);
                calls.add("resume");
                return historical;
            });

    @AfterEach void close() { db.shutdown(); }

    private static RuntimeSnapshot snapshot(Workspace workspace, boolean allow) {
        var rule = new Rule("rule", Source.MAISON, ROUTE, "REGISTERED", BigDecimal.ONE,
                new BigDecimal("100"), allow);
        byte[] bytes = new Rules(workspace, workspace.equals(WORKSPACE) ? List.of(rule) : List.of()).encode();
        try {
            var hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            var parts = new ReleaseManifest.Components(hash, hash, hash, hash);
            var manifest = new ReleaseManifest(workspace, null, 1, 1, "APR", hash, hash, GROUP, parts, null);
            return new RuntimeSnapshot(manifest, bytes, bytes, bytes, bytes);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private Decision run(Use use) {
        return tx.execute(status -> engine.decide("session", use, "ref"));
    }

    private void forbidden(Runnable call) {
        assertEquals(DcErrorCode.FORBIDDEN, assertThrows(DcException.class, call::run).getErrorCode());
    }

    @Test void newAndExistingOrdersUseDifferentVersionsAndRecheckMerchantGrants() {
        assertEquals(Reason.RULE_DENIED, run(NEW_ORDER).reason());
        assertEquals(List.of("authorize", "current", "grants"), calls);
        calls.clear();
        sale = new AuthorizedSale(CONTINUE_ORDER, "ref", SCOPE, FACTS, original);
        assertEquals(new Decision(original, Reason.ALLOWED, "rule", Source.MAISON), run(CONTINUE_ORDER));
        assertEquals(List.of("authorize", "resume", "grants"), calls);
        grants = new Grants(GROUP, Set.of());
        assertEquals(Reason.NOT_GRANTED, run(CONTINUE_ORDER).reason());
        grants = null;
        assertEquals(Reason.NOT_GRANTED, run(CONTINUE_ORDER).reason());
    }

    @Test void operationReferenceAndSellingTupleAreCheckedBeforeReadingAnySnapshot() {
        for (var wrong : List.of(scope("t", "M", "FR", "seller"), scope("T", "m", "FR", "seller"),
                scope("T", "M", "DE", "seller"), scope("T", "M", "FR", "Seller"))) {
            sale = new AuthorizedSale(NEW_ORDER, "ref", wrong, FACTS, null);
            forbidden(() -> run(NEW_ORDER));
        }
        sale = new AuthorizedSale(NEW_ORDER, "another", SCOPE, FACTS, null);
        forbidden(() -> run(NEW_ORDER));
        sale = new AuthorizedSale(CONTINUE_ORDER, "ref", SCOPE, FACTS, original);
        forbidden(() -> run(NEW_ORDER));
        forbidden(() -> tx.execute(status -> engine.decide("expired", NEW_ORDER, "ref")));
        assertTrue(calls.stream().allMatch("authorize"::equals));
    }

    @Test void missingOrDraftPinsCannotFallBackToTheCurrentRelease() {
        sale = new AuthorizedSale(NEW_ORDER, "ref", SCOPE, FACTS, original);
        forbidden(() -> run(NEW_ORDER));
        for (String invalid : new String[]{null, "", "draft/1/1"}) {
            sale = new AuthorizedSale(CONTINUE_ORDER, "ref", SCOPE, FACTS, invalid);
            assertThrows(IllegalArgumentException.class, () -> run(CONTINUE_ORDER));
        }
        assertTrue(calls.stream().allMatch("authorize"::equals));
    }

    @Test void foreignOrSubstitutedSnapshotsCannotReachMerchantGrants() {
        current = snapshot(new Workspace("T", "other"), true);
        forbidden(() -> run(NEW_ORDER));
        sale = new AuthorizedSale(CONTINUE_ORDER, "ref", SCOPE, FACTS, original);
        historical = snapshot(WORKSPACE, false);
        forbidden(() -> run(CONTINUE_ORDER));
        historical = null;
        forbidden(() -> run(CONTINUE_ORDER));
        assertFalse(calls.contains("grants"));
    }

    @Test void aConnectionBoundOnlyForCleanupCannotSupplyTheOrderTransaction() {
        var secondary = new org.springframework.jdbc.datasource.DelegatingDataSource(db) {
            @Override public java.sql.Connection getConnection() throws java.sql.SQLException {
                var connection = super.getConnection();
                connection.setAutoCommit(false);
                return connection;
            }
        };
        var other = new JdbcTemplate(secondary);
        var boundary = new OrderPaymentEligibility(other, new DataSourceTransactionManager(secondary),
                new Authority() {
                    public Optional<AuthorizedSale> authorizeAndLock(String token, Use use, String reference) {
                        return fail("No order transaction owns this connection");
                    }
                    public Grants lockGrants(Route route) { return fail("Unexpected grant lookup"); }
                }, workspace -> first, (workspace, id) -> first);
        tx.executeWithoutResult(status -> {
            other.queryForObject("SELECT 1", Integer.class);
            assertTrue(org.springframework.transaction.support.TransactionSynchronizationManager.hasResource(secondary));
            assertThrows(IllegalStateException.class, () -> boundary.decide("session", NEW_ORDER, "ref"));
        });
    }

    @Test void missingAndReadOnlyTransactionsCannotResolveIdentityOrPolicy() {
        assertThrows(IllegalStateException.class, () -> engine.decide("session", NEW_ORDER, "ref"));
        tx.setReadOnly(true);
        assertThrows(IllegalStateException.class, () -> run(NEW_ORDER));
        assertTrue(calls.isEmpty());
    }
}
