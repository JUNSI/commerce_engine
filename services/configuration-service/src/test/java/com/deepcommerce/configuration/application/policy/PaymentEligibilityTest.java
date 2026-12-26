package com.deepcommerce.configuration.application.policy;

import com.deepcommerce.platform.policy.PaymentEligibility;
import com.deepcommerce.platform.policy.PaymentEligibility.*;
import com.deepcommerce.platform.release.ReleaseManifest;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;
import com.deepcommerce.platform.release.RuntimeSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class PaymentEligibilityTest {
    private static final Workspace A = new Workspace("tenant", "A");
    private static final String GROUP = "e".repeat(64);
    private static final Route WEB = route(A, "WEB", "web-fr", Sale.DIRECT);
    private static final Route CRC = route(A, "CRC", "crc-fr", Sale.ASSISTED);
    private static final Route RETAIL = route(A, "RETAIL", "boutique", Sale.ASSISTED);
    private static final Grants GRANTS = new Grants(GROUP, Set.of(WEB, CRC, RETAIL));
    private static final Rule ALLOW = rule("base", WEB, "1", "100", true);
    private static final Rule DENY = rule("limit", WEB, "100", "200", false);
    private static final Rules LIVE = new Rules(A, List.of(DENY, ALLOW));
    private final RuntimeSnapshot snapshot = snapshot(A, LIVE.encode(), 1);
    private final String version = snapshot.manifest().releaseId();
    private final PaymentEligibility engine = new PaymentEligibility(snapshot);

    private static Route route(Workspace workspace, String type, String channel, Sale sale) {
        return new Route(workspace, "FR", "seller", type, channel, sale, "merchant", "CARD", "EUR");
    }

    private static Facts facts(Route route, String amount) {
        return new Facts(route, "REGISTERED", new BigDecimal(amount));
    }

    private static Rule rule(String id, Route route, String from, String until, boolean allow) {
        return new Rule(id, Source.CHANNEL, route, "REGISTERED", new BigDecimal(from), new BigDecimal(until), allow);
    }

    private static RuntimeSnapshot snapshot(Workspace scope, byte[] bytes, int draft) {
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            var parts = new ReleaseManifest.Components(hash, hash, hash, hash);
            var manifest = new ReleaseManifest(scope, null, draft, 1, "approval", hash, hash, GROUP, parts, null);
            return new RuntimeSnapshot(manifest, bytes, bytes, bytes, bytes);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    @Test void adjacentBandsUseExactDecimalBoundariesAndReportSource() {
        assertEquals(Reason.NO_RULE, engine.decide(version, facts(WEB, "0.99"), GRANTS).reason());
        var allowed = new Decision(version, Reason.ALLOWED, "base", Source.CHANNEL);
        assertEquals(allowed, engine.decide(version, facts(WEB, "1.000"), GRANTS));
        assertEquals(allowed, engine.decide(version, facts(WEB, "99.99"), GRANTS));
        assertEquals(new Decision(version, Reason.RULE_DENIED, "limit", Source.CHANNEL),
                engine.decide(version, facts(WEB, "100"), GRANTS));
        assertEquals(Reason.NO_RULE, engine.decide(version, facts(WEB, "200"), GRANTS).reason());
    }

    @Test void lastCentCanBeExplicitlyAllowedOrDeniedInDraftAndPinnedRules() {
        String previous = "9999999999999999.98";
        String maximum = "9999999999999999.99";
        var last = facts(WEB, maximum);
        assertEquals(Reason.NO_RULE, engine.decide(version, last, GRANTS).reason());
        for (boolean allow : List.of(true, false)) {
            var terminal = rule("last", WEB, maximum, "10000000000000000.00", allow);
            assertEquals(terminal, rule("last", WEB, maximum, "1e16", allow));
            var ranges = new Rules(A, List.of(terminal, rule("previous", WEB, previous, maximum, !allow)));
            var draft = new Draft(8, 3, version, ranges);
            var next = snapshot(A, ranges.encode(), 8);
            var active = new PaymentEligibility(next);
            for (String amount : List.of(previous, maximum)) {
                var request = facts(WEB, amount);
                var expected = amount.equals(maximum) == allow ? Reason.ALLOWED : Reason.RULE_DENIED;
                String policy = amount.equals(maximum) ? "last" : "previous";
                var preview = engine.compare(draft, request, GRANTS);
                assertEquals(Reason.NO_RULE, preview.live().reason());
                assertEquals(new Decision("draft/8/3", expected, policy, Source.CHANNEL), preview.draft());
                String id = next.manifest().releaseId();
                assertEquals(new Decision(id, expected, policy, Source.CHANNEL), active.decide(id, request, GRANTS));
                assertEquals(Reason.NOT_GRANTED, active.decide(id, request, null).reason());
            }
        }
    }

    @Test void exclusiveEndDoesNotExpandPayableAmountsOrAdmitFractionalCents() {
        for (String invalid : List.of("10000000000000000.00", "10000000000000000.01", "9999999999999999.991")) {
            assertThrows(IllegalArgumentException.class, () -> facts(WEB, invalid));
            assertThrows(IllegalArgumentException.class, () -> rule("start", WEB, invalid, "1e16", true));
        }
        for (String invalid : List.of("10000000000000000.01", "9999999999999999.999", "1e17")) {
            assertThrows(IllegalArgumentException.class, () -> rule("end", WEB, "1", invalid, true));
        }
    }

    @Test void rejectOverlapRegardlessOfInputOrderOrOutcomeAndRejectForeignRules() {
        for (boolean allow : List.of(false, true)) {
            Rule overlap = rule("overlap", WEB, "99.99", "150", allow);
            assertThrows(IllegalArgumentException.class, () -> new Rules(A, List.of(ALLOW, overlap)));
            assertThrows(IllegalArgumentException.class, () -> new Rules(A, List.of(overlap, ALLOW)));
        }
        assertThrows(IllegalArgumentException.class, () -> new Rules(A, List.of(ALLOW, rule("base", CRC, "1", "2", true))));
        assertThrows(IllegalArgumentException.class, () -> new Rules(new Workspace("tenant", "B"), List.of(ALLOW)));
        assertThrows(IllegalArgumentException.class, () -> rule("empty", WEB, "10", "10.00", true));
    }

    @Test void absentStaleOrRevokedCapabilityCannotBeRecreatedByAnAllowRule() {
        var request = facts(WEB, "10");
        for (var grants : Arrays.asList(null, new Grants(GROUP, Set.of()), new Grants("b".repeat(64), Set.of(WEB)),
                new Grants(GROUP, Set.of(CRC)))) {
            var denied = engine.decide(version, request, grants);
            assertFalse(denied.eligible());
            assertEquals(Reason.NOT_GRANTED, denied.reason());
            assertNull(denied.policyId());
        }
    }

    @Test void sameIdentifiersInAnotherTenantOrMaisonRevealNoReleaseOrRule() {
        for (var foreign : List.of(new Workspace("Tenant", "A"), new Workspace("tenant", "a"))) {
            var other = route(foreign, "WEB", "web-fr", Sale.DIRECT);
            assertEquals(new Decision(null, Reason.WRONG_SCOPE, null, null),
                    engine.decide(version, facts(other, "10"), new Grants(GROUP, Set.of(other))));
            assertThrows(IllegalArgumentException.class, () -> new PaymentEligibility(snapshot(foreign, LIVE.encode(), 2)));
            assertThrows(IllegalArgumentException.class, () -> engine.compare(
                    new Draft(2, 0, version, new Rules(foreign, List.of())), facts(WEB, "10"), GRANTS));
        }
    }

    @Test void grantsAndRulesCannotBeRecombinedAcrossTransactionDimensions() {
        var variants = List.of(route(A, "WEB", "web-fr", Sale.ASSISTED), route(A, "CRC", "web-fr", Sale.DIRECT),
                route(A, "WEB", "other", Sale.DIRECT),
                new Route(A,"DE","seller","WEB","web-fr",Sale.DIRECT,"merchant","CARD","EUR"),
                new Route(A,"FR","Seller","WEB","web-fr",Sale.DIRECT,"merchant","CARD","EUR"),
                new Route(A,"FR","seller","WEB","web-fr",Sale.DIRECT,"Merchant","CARD","EUR"),
                new Route(A,"FR","seller","WEB","web-fr",Sale.DIRECT,"merchant","WIRE","EUR"),
                new Route(A,"FR","seller","WEB","web-fr",Sale.DIRECT,"merchant","CARD","USD"));
        for (var route : variants) {
            assertEquals(Reason.NOT_GRANTED, engine.decide(version, facts(route, "5"), GRANTS).reason());
            assertEquals(Reason.NO_RULE, engine.decide(version, facts(route, "5"), new Grants(GROUP, Set.of(route))).reason());
        }
        assertEquals(Reason.NO_RULE, engine.decide(version, new Facts(WEB, "VIC", BigDecimal.TEN), GRANTS).reason());
    }

    @Test void threeChannelComparisonDoesNotChangeLiveStateOrAuthorizeADraftForExecution() {
        var rules = new Rules(A, List.of(rule("assisted", CRC, "1", "100", true),
                rule("shop", RETAIL, "1", "100", false)));
        var draft = new Draft(2, 3, version, rules);
        var web = engine.compare(draft, facts(WEB, "10"), GRANTS);
        assertTrue(web.live().eligible());
        assertFalse(web.draft().eligible());
        var crc = engine.compare(draft, facts(CRC, "10"), GRANTS);
        assertFalse(crc.live().eligible());
        assertTrue(crc.draft().eligible());
        assertEquals("draft/2/3", crc.draft().version());
        assertEquals(Reason.WRONG_RELEASE, engine.decide(crc.draft().version(), facts(CRC, "10"), GRANTS).reason());
        assertEquals(Reason.RULE_DENIED, engine.compare(draft, facts(RETAIL, "10"), GRANTS).draft().reason());
        assertEquals(web, engine.compare(draft, facts(WEB, "10"), GRANTS));
        assertEquals(Reason.NOT_GRANTED, engine.compare(draft, facts(CRC, "10"), null).draft().reason());
        assertThrows(IllegalArgumentException.class, () -> engine.compare(new Draft(2, 3, GROUP, rules), facts(CRC, "10"), GRANTS));
    }

    @Test void replacementCannotChangeAnOrderPinnedToThePreviousVersion() {
        var next = snapshot(A, new Rules(A, List.of(DENY)).encode(), 2);
        var replacement = new PaymentEligibility(next);
        var request = facts(WEB, "5");
        assertTrue(engine.decide(version, request, GRANTS).eligible());
        assertEquals(Reason.WRONG_RELEASE, replacement.decide(version, request, GRANTS).reason());
        assertEquals(Reason.NO_RULE, replacement.decide(next.manifest().releaseId(), request, GRANTS).reason());
        assertEquals(engine.decide(version, request, GRANTS),
                new PaymentEligibility(snapshot).decide(version, request, GRANTS));
    }

    @Test void malformedOrAmbiguousBytesNeverBecomeAUsablePolicy() {
        byte[] original = LIVE.encode();
        byte[] extra = Arrays.copyOf(original, original.length + 1);
        extra[original.length] = ' ';
        assertThrows(IllegalArgumentException.class, () -> new PaymentEligibility(snapshot(A, extra, 2)));
        assertThrows(IllegalArgumentException.class, () -> new PaymentEligibility(snapshot(A, new byte[]{1}, 2)));
        assertThrows(SecurityException.class, () -> new RuntimeSnapshot(snapshot.manifest(), original, extra, original, original));
    }

    @Test void invalidInputsAreRejectedBeforeDecision() {
        for (String amount : List.of("0", "-1", "0.001", "1e16")) {
            assertThrows(IllegalArgumentException.class, () -> facts(WEB, amount));
        }
        assertThrows(IllegalArgumentException.class, () -> new Facts(WEB, "*", BigDecimal.TEN));
        assertThrows(IllegalArgumentException.class, () -> route(A, "WEB", " ", Sale.DIRECT));
        assertThrows(IllegalArgumentException.class, () -> new Workspace("default", "A"));
    }
}
