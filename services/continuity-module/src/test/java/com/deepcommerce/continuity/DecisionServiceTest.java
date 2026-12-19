package com.deepcommerce.continuity;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static com.deepcommerce.continuity.ContinuityPolicy.*;
import static com.deepcommerce.continuity.ContinuityPolicy.Mode.*;
import static com.deepcommerce.continuity.ContinuityPolicy.Operation.*;
import static com.deepcommerce.continuity.Decision.*;
import static com.deepcommerce.continuity.Decision.Action.*;
import static com.deepcommerce.continuity.Decision.Outcome.*;
import static com.deepcommerce.continuity.DecisionService.*;
import static com.deepcommerce.continuity.DecisionService.Result.*;
import static org.junit.jupiter.api.Assertions.*;

class DecisionServiceTest {
    private final Instant now = Instant.parse("2026-12-18T00:00:00Z");
    private final Scope scope = new Scope("tenant", "A", "FR", "seller", "web", "owner", "node", "sku", "EUR");
    private final UUID ref = UUID.randomUUID();
    private final String release = "a".repeat(64);
    private final DecisionService engine = new DecisionService();

    private Request request(Operation op) { return new Request(ref, scope, op, release, BigDecimal.TEN, 2); }

    private ContinuityPolicy policy(Operation op, Mode mode) {
        return new ContinuityPolicy(scope, release, "policy", op, "connector", now.minusSeconds(120),
                now.plusSeconds(120), Duration.ofSeconds(60), mode, BigDecimal.TEN, 2);
    }

    private Evidence evidence(Request r, Result result, int age) {
        return new Evidence(UUID.randomUUID(), r, "connector", result, now.minusSeconds(age), now.plusSeconds(300));
    }

    private Decision decide(Operation op, Mode mode, Result result) {
        var r = request(op);
        return engine.decide(policy(op, mode), r, evidence(r, result, 0), evidence(r, CONFIRMED, 1), now);
    }

    @Test void managementOfflineDoesNotRequireRemotePolicyOrClockAndTraceIsRepeatable() {
        var r = request(BROWSE_STOCK);
        var cached = evidence(r, CONFIRMED, 59);
        var failure = evidence(r, TIMEOUT, 0);
        var p = policy(BROWSE_STOCK, CACHED_DISPLAY);
        var d = engine.decide(p, r, failure, cached, now);
        assertEquals(d, new DecisionService().decide(p, r, failure, cached, now));
        assertEquals(ALLOW_WITH_LIMIT, d.outcome());
        assertEquals(Set.of(DISPLAY_CACHED), d.allowedActions());
        assertEquals(new Trace(ref, BROWSE_STOCK, release, "policy", "connector", TIMEOUT, now,
                failure.id(), cached.id()), d.trace());
        assertThrows(UnsupportedOperationException.class, () -> d.allowedActions().add(Action.SAVE_BASKET));
        assertFalse(d.toString().contains("seller"));
        assertFalse(failure.toString().contains("tenant"));
    }

    @Test void explicitRefusalsAndConfigurationErrorsCannotUseFallback() {
        for (var result : List.of(REFUSED, OUT_OF_STOCK, AUTHORIZATION_ERROR, CONFIGURATION_ERROR)) {
            for (var mode : Mode.values()) {
                var d = decide(mode == CACHED_DISPLAY ? BROWSE_STOCK : RESERVE_STOCK, mode, result);
                assertEquals(DENY, d.outcome());
                assertEquals(result.name(), d.reason().name());
                assertNull(d.trace().cacheId());
                assertTrue(Set.of(KEEP_INPUT).containsAll(d.allowedActions()));
            }
        }
    }

    @Test void neverCreatesAnOrderOrInventoryPromiseOnTimeout() {
        for (var result : List.of(TIMEOUT, UNAVAILABLE)) {
            assertEquals(DENY, decide(RESERVE_STOCK, STRICT, result).outcome());
            assertEquals(Set.of(KEEP_INPUT, Action.SAVE_BASKET),
                    decide(RESERVE_STOCK, Mode.SAVE_BASKET, result).allowedActions());
            var d = decide(RESERVE_STOCK, Mode.REQUEST_CONFIRMATION, result);
            assertEquals(PENDING, d.outcome());
            assertEquals(Reason.NO_STOCK_PROMISE, d.reason());
            assertEquals(Set.of(KEEP_INPUT, Action.REQUEST_CONFIRMATION), d.allowedActions());
        }
    }

    @Test void uncertainWriteCanOnlyQueryOriginalAndRiskReviewIsNotPass() {
        for (var op : List.of(RISK_CHECK, PAYMENT)) {
            for (var result : List.of(TIMEOUT, UNKNOWN, UNAVAILABLE)) {
                var d = decide(op, STRICT, result);
                assertEquals(PENDING, d.outcome());
                assertEquals(Set.of(QUERY_ORIGINAL), d.allowedActions());
                assertEquals(ref, d.trace().reference());
            }
            assertEquals(DENY, decide(op, STRICT, REFUSED).outcome());
        }
        assertEquals(PENDING, decide(RISK_CHECK, STRICT, REVIEW).outcome());
        assertEquals(DENY, decide(PAYMENT, STRICT, REVIEW).outcome());
        assertEquals(ALLOW, decide(RISK_CHECK, STRICT, CONFIRMED).outcome());
        assertEquals(Set.of(QUERY_ORIGINAL), decide(RESERVE_STOCK, Mode.SAVE_BASKET, UNKNOWN).allowedActions());
    }

    @Test void limitsAreInclusiveAndCannotBeUsedToAuthorizeNewOrders() {
        var p = policy(RESERVE_STOCK, Mode.REQUEST_CONFIRMATION);
        for (var r : List.of(new Request(ref, scope, RESERVE_STOCK, release, new BigDecimal("10.01"), 2),
                new Request(ref, scope, RESERVE_STOCK, release, BigDecimal.TEN, 3))) {
            var d = engine.decide(p, r, evidence(r, TIMEOUT, 0), null, now);
            assertEquals(Reason.OUTSIDE_LIMIT, d.reason());
            assertEquals(DENY, d.outcome());
        }
        assertEquals(PENDING, decide(RESERVE_STOCK, Mode.REQUEST_CONFIRMATION, TIMEOUT).outcome());
    }

    @Test void cacheMustPrecedeFailureBeFreshAndMatchSourceAndOriginalRequest() {
        var r = request(BROWSE_STOCK);
        var p = policy(BROWSE_STOCK, CACHED_DISPLAY);
        var timeout = evidence(r, TIMEOUT, 2);
        var other = new Request(UUID.randomUUID(), scope, BROWSE_STOCK, release, BigDecimal.TEN, 2);
        for (var bad : Arrays.asList(null, evidence(r, CONFIRMED, 60), evidence(r, CONFIRMED, 1),
                evidence(r, REFUSED, 3), evidence(other, CONFIRMED, 3),
                new Evidence(UUID.randomUUID(), r, "wrong", CONFIRMED, now.minusSeconds(3), now.plusSeconds(1)),
                new Evidence(UUID.randomUUID(), r, "connector", CONFIRMED, now.minusSeconds(3), now))) {
            var d = engine.decide(p, r, timeout, bad, now);
            assertEquals(Reason.CACHE_UNUSABLE, d.reason());
            assertNull(d.trace().cacheId());
        }
    }

    @Test void failClosedOnStaleOrForeignObservationAndPolicy() {
        var r = request(BROWSE_STOCK);
        var p = policy(BROWSE_STOCK, CACHED_DISPLAY);
        var cache = evidence(r, CONFIRMED, 30);
        var foreign = new Scope("tenant", "a", "FR", "seller", "web", "owner", "node", "sku", "EUR");
        for (var other : List.of(request(RESERVE_STOCK), new Request(ref, foreign, BROWSE_STOCK, release, BigDecimal.TEN, 2),
                new Request(ref, scope, BROWSE_STOCK, "b".repeat(64), BigDecimal.TEN, 2))) {
            var d = engine.decide(p, other, evidence(other, CONFIRMED, 0), cache, now);
            assertEquals(Reason.POLICY_UNAVAILABLE, d.reason());
            assertNull(d.trace().policyId());
            assertEquals(Reason.INVALID_EVIDENCE, engine.decide(p, r, evidence(other, CONFIRMED, 0), cache, now).reason());
        }
        for (var age : List.of(-1, 60)) {
            assertEquals(DENY, engine.decide(p, r, evidence(r, CONFIRMED, age), cache, now).outcome());
        }
        assertEquals(DENY, engine.decide(null, r, cache, cache, now).outcome());
        assertEquals(DENY, engine.decide(p, r, null, cache, now).outcome());
        assertEquals(Reason.POLICY_UNAVAILABLE, engine.decide(p, r, cache, cache, p.expiresAt()).reason());
    }

    @Test void unsupportedFallbacksAndMissingScopeAreInvalid() {
        for (var op : List.of(PAYMENT, RISK_CHECK, RESERVE_STOCK)) {
            assertThrows(IllegalArgumentException.class, () -> policy(op, CACHED_DISPLAY));
        }
        assertThrows(IllegalArgumentException.class, () -> policy(PAYMENT, Mode.REQUEST_CONFIRMATION));
        assertThrows(IllegalArgumentException.class, () -> new Scope("default","A","FR","s","c","o","n","r","EUR"));
        assertThrows(IllegalArgumentException.class, () -> new Scope("t","*","FR","s","c","o","n","r","EUR"));
    }
}
