package com.deepcommerce.adapterframework.operation;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ScopedOperationExecutorTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);

    static MockEnvironment fixtureEnvironment() {
        var environment = new MockEnvironment().withProperty("ce.adapters.allow-fixtures", "true");
        environment.setActiveProfiles("test");
        return environment;
    }

    static OmsOperationRequest mutation(String tenant, String connector) {
        return new OmsOperationRequest(new OperationScope(tenant, connector), "request-original", new OmsCommand.Handoff("synthetic-order"));
    }

    static OmsOperationRequest query(String tenant, String connector, String externalId) {
        return new OmsOperationRequest(new OperationScope(tenant, connector), "query-request",
                new OmsCommand.QueryOriginal("request-original", externalId));
    }

    static ExternalObservation success() { return new ExternalObservation(OperationStatus.SUCCEEDED, "synthetic-external-1", "PROVIDER_ACCEPTED"); }

    static ScopedOperationExecutor fixtureExecutor(Duration timeout, int concurrency, int retries) {
        return new ScopedOperationExecutor(scope -> new ConnectorPolicy(timeout, concurrency, retries), CLOCK, 8, fixtureEnvironment());
    }

    @Test
    void connectorTenantTimeoutBudgetsAreIndependent() {
        try (var executor = new ScopedOperationExecutor(scope -> new ConnectorPolicy(
                Duration.ofMillis(scope.tenantId().equals("tenant-a") ? 20 : 500), 1, 1), CLOCK, 2, fixtureEnvironment())) {
            for (String tenant : new String[]{"tenant-a", "tenant-b"}) {
                var result = executor.execute(mutation(tenant, "oms-a"), OperationSource.SIMULATED, () -> {
                    Thread.sleep(75); return success();
                });
                assertEquals(tenant.equals("tenant-a") ? OperationStatus.UNKNOWN : OperationStatus.SUCCEEDED, result.status());
            }
        }
    }

    @Test
    void allFiveOutcomesRetainScopeCorrelationTimeAndSource() {
        try (var executor = fixtureExecutor(Duration.ofSeconds(1), 1, 2)) {
            var request = mutation("tenant-a", "oms-a");
            for (OperationStatus status : OperationStatus.values()) {
                var result = executor.execute(request, OperationSource.SIMULATED,
                        () -> new ExternalObservation(status, "synthetic-external-1", "SYNTHETIC_PROVIDER_RESPONSE"));
                assertEquals(status, result.status());
                assertSame(request, result.request());
                assertEquals("synthetic-external-1", result.externalOperationId());
                assertEquals(CLOCK.instant(), result.observedAt());
                assertEquals(OperationSource.SIMULATED, result.source());
            }
        }
    }

    @Test
    void mutationTimeoutIsUnknownAndDoesNotAutomaticallyRepeat() {
        var calls = new AtomicInteger();
        try (var executor = fixtureExecutor(Duration.ofMillis(60), 1, 3)) {
            var result = executor.execute(mutation("tenant-a", "oms-a"), OperationSource.FIXTURE, () -> {
                calls.incrementAndGet();
                Thread.sleep(1000);
                return success();
            });
            assertEquals(OperationStatus.UNKNOWN, result.status());
            assertEquals("CONNECTOR_TIMEOUT", result.reasonCode());
            assertEquals(1, calls.get());
        }
    }

    @Test
    void lostResponseDoesNotInventFailureOrRepeatAcceptedOperationAndOriginalCanBeQueried() {
        var accepted = new ConcurrentHashMap<OperationScope, String>();
        var calls = new AtomicInteger();
        try (var executor = fixtureExecutor(Duration.ofSeconds(1), 1, 3)) {
            var request = mutation("tenant-a", "oms-a");
            var uncertain = executor.execute(request, OperationSource.SIMULATED, () -> {
                accepted.put(request.scope(), "synthetic-external-1");
                calls.incrementAndGet();
                throw new ConnectorFault(ConnectorFault.Kind.UNCERTAIN);
            });
            assertEquals(OperationStatus.UNKNOWN, uncertain.status());
            assertEquals(1, calls.get());
            var original = query("tenant-a", "oms-a", null);
            var resolved = executor.execute(original, OperationSource.SIMULATED,
                    () -> new ExternalObservation(OperationStatus.SUCCEEDED, accepted.get(original.scope()), "QUERY_ORIGINAL"));
            assertEquals(OperationStatus.SUCCEEDED, resolved.status());
            assertEquals("synthetic-external-1", resolved.externalOperationId());
            assertEquals("request-original", ((OmsCommand.QueryOriginal) resolved.request().command()).originalRequestReference());
            assertNull(accepted.get(new OperationScope("tenant-b", "oms-a")));
            assertEquals(OperationSource.SIMULATED, resolved.source());
        }
    }

    @Test
    void wrongCredentialsAndMutationTransportFailuresAreNeverRetried() {
        for (var fault : ConnectorFault.Kind.values()) {
            var calls = new AtomicInteger();
            try (var executor = fixtureExecutor(Duration.ofSeconds(1), 1, 3)) {
                var result = executor.execute(mutation("tenant-a", "oms-a"), OperationSource.SIMULATED, () -> {
                    calls.incrementAndGet();
                    throw new ConnectorFault(fault);
                });
                assertEquals(fault == ConnectorFault.Kind.MISCONFIGURED ? OperationStatus.MISCONFIGURED : OperationStatus.UNKNOWN, result.status());
                assertEquals(1, calls.get());
            }
        }
    }

    @Test
    void originalQueryRetriesOnlyClassifiedTransientFailuresWithinItsOwnLimit() {
        var calls = new AtomicInteger();
        try (var executor = fixtureExecutor(Duration.ofSeconds(1), 1, 3)) {
            var result = executor.execute(query("tenant-a", "oms-a", null), OperationSource.SIMULATED, () -> {
                if (calls.incrementAndGet() < 3) throw new ConnectorFault(ConnectorFault.Kind.UNAVAILABLE);
                return success();
            });
            assertEquals(OperationStatus.SUCCEEDED, result.status());
            assertEquals(3, calls.get());
        }
    }

    @Test
    void originalQueryDoesNotRetryCredentialsOrUnknownErrors() {
        for (var fault : new ConnectorFault.Kind[]{ConnectorFault.Kind.MISCONFIGURED, ConnectorFault.Kind.UNCERTAIN}) {
            var calls = new AtomicInteger();
            try (var executor = fixtureExecutor(Duration.ofSeconds(1), 1, 3)) {
                var result = executor.execute(query("tenant-a", "oms-a", null), OperationSource.SIMULATED, () -> {
                    calls.incrementAndGet();
                    throw new ConnectorFault(fault);
                });
                assertNotEquals(OperationStatus.SUCCEEDED, result.status());
                assertEquals(1, calls.get());
            }
        }
    }

    @Test
    void busyUninterruptibleTenantCannotExhaustAnotherTenantOrConnector() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = fixtureExecutor(Duration.ofMillis(100), 1, 2)) {
            var result = executor.execute(mutation("tenant-a", "slow-oms"), OperationSource.SIMULATED, () -> {
                started.countDown();
                while (release.getCount() > 0) {
                    try { release.await(); } catch (InterruptedException ignored) { /* Deliberately ignores cancellation. */ }
                }
                return success();
            });
            assertTrue(started.await(1, TimeUnit.SECONDS));
            assertEquals(OperationStatus.UNKNOWN, result.status());
            var neverCalled = new AtomicInteger();
            var blocked = executor.execute(mutation("tenant-a", "slow-oms"), OperationSource.SIMULATED, () -> {
                neverCalled.incrementAndGet(); return success();
            });
            assertEquals(OperationStatus.UNAVAILABLE, blocked.status());
            assertEquals(0, neverCalled.get());
            assertEquals(OperationStatus.SUCCEEDED, executor.execute(mutation("tenant-b", "slow-oms"), OperationSource.SIMULATED, () -> {
                assertFalse(Thread.currentThread().getName().contains("ForkJoinPool"));
                return success();
            }).status());
            assertEquals(OperationStatus.SUCCEEDED, executor.execute(mutation("tenant-a", "other-oms"), OperationSource.SIMULATED, ScopedOperationExecutorTest::success).status());
        } finally { release.countDown(); }
    }

    @Test
    void policyTimeoutAndRetryAreScopedAndScopeRegistryIsBounded() {
        try (var executor = new ScopedOperationExecutor(scope -> new ConnectorPolicy(Duration.ofMillis(10), 1,
                scope.tenantId().equals("tenant-a") ? 1 : 2), CLOCK, 2, fixtureEnvironment())) {
            for (String tenant : new String[]{"tenant-a", "tenant-b"}) {
                var calls = new AtomicInteger();
                assertEquals(OperationStatus.UNAVAILABLE, executor.execute(query(tenant, "oms-a", null), OperationSource.SIMULATED, () -> {
                    calls.incrementAndGet(); throw new ConnectorFault(ConnectorFault.Kind.UNAVAILABLE);
                }).status());
                assertEquals(tenant.equals("tenant-a") ? 1 : 2, calls.get());
            }
            // Completed scopes do not permanently consume admission capacity.
            assertEquals(OperationStatus.SUCCEEDED, executor.execute(mutation("tenant-c", "oms-a"), OperationSource.SIMULATED, ScopedOperationExecutorTest::success).status());
        }
    }

    @Test
    void activeScopeCannotBeRecycledButNextTenantCanReplaceItAfterActualExit() throws Exception {
        var release = new CountDownLatch(1);
        var exited = new CountDownLatch(1);
        var attempts = new AtomicInteger();
        try (var executor = new ScopedOperationExecutor(scope -> new ConnectorPolicy(Duration.ofMillis(150), 1, 3), CLOCK, 1, fixtureEnvironment())) {
            assertEquals(OperationStatus.UNAVAILABLE, executor.execute(query("tenant-a", "oms-a", null), OperationSource.SIMULATED, () -> {
                attempts.incrementAndGet();
                while (release.getCount() > 0) {
                    try { release.await(); } catch (InterruptedException ignored) { /* Noncooperative external client. */ }
                }
                exited.countDown();
                throw new ConnectorFault(ConnectorFault.Kind.UNAVAILABLE);
            }).status());
            assertEquals(OperationStatus.UNAVAILABLE, executor.execute(mutation("tenant-b", "oms-a"), OperationSource.SIMULATED, ScopedOperationExecutorTest::success).status());
            release.countDown();
            assertTrue(exited.await(1, TimeUnit.SECONDS));
            ExternalOperationResult replacement = null;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
            do {
                replacement = executor.execute(mutation("tenant-b", "oms-a"), OperationSource.SIMULATED, ScopedOperationExecutorTest::success);
                if (replacement.status() == OperationStatus.SUCCEEDED) break;
                Thread.sleep(1);
            } while (System.nanoTime() < deadline);
            assertEquals(OperationStatus.SUCCEEDED, replacement.status());
            assertEquals(1, attempts.get(), "A query cannot start another attempt after its caller times out");
        } finally { release.countDown(); }
    }

    @Test
    void productionDefaultsRefuseSyntheticSourcesAndClosedExecutorRefusesCalls() {
        var calls = new AtomicInteger();
        try (var executor = new ScopedOperationExecutor()) {
            for (var source : new OperationSource[]{OperationSource.FIXTURE, OperationSource.SIMULATED}) {
                assertEquals(OperationStatus.MISCONFIGURED, executor.execute(mutation("tenant-a", "oms-a"), source, () -> {
                    calls.incrementAndGet(); return success();
                }).status());
            }
            assertEquals(0, calls.get());
            executor.close();
            assertEquals(OperationStatus.UNAVAILABLE, executor.execute(mutation("tenant-a", "oms-a"), OperationSource.REAL, ScopedOperationExecutorTest::success).status());
        }
    }

    @Test
    void mismatchedOriginalIdAndMalformedSuccessNeverBecomeSuccess() {
        try (var executor = fixtureExecutor(Duration.ofSeconds(1), 1, 1)) {
            assertEquals(OperationStatus.UNKNOWN, executor.execute(query("tenant-a", "oms-a", "other-original-id"), OperationSource.SIMULATED, ScopedOperationExecutorTest::success).status());
            assertEquals(OperationStatus.UNKNOWN, executor.execute(mutation("tenant-a", "oms-a"), OperationSource.SIMULATED,
                    () -> new ExternalObservation(OperationStatus.SUCCEEDED, null, "BAD_PROVIDER_RESPONSE")).status());
            assertEquals(OperationStatus.UNKNOWN, executor.execute(mutation("tenant-a", "oms-a"), OperationSource.SIMULATED,
                    () -> null).status());
        }
    }
}
