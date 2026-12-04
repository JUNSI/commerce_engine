package com.deepcommerce.adapterframework.operation;

import com.deepcommerce.adapterframework.http.ResilienceBudget;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.Function;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.MDC;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;

/** Bounded per-scope admission and workers. A hung connector cannot occupy common-pool threads. */
public final class ScopedOperationExecutor implements AutoCloseable {
    private record Lane(ConnectorPolicy policy, ThreadPoolExecutor pool, Semaphore permits) { }
    private final Map<OperationScope, Lane> lanes = new HashMap<>();
    private final Function<OperationScope, ConnectorPolicy> policies;
    private final Clock clock;
    private final int maxScopes;
    private final Environment environment;
    private boolean closed;

    public ScopedOperationExecutor(Function<OperationScope, ConnectorPolicy> policies, Clock clock, int maxScopes) {
        this(policies, clock, maxScopes, new StandardEnvironment());
    }

    public ScopedOperationExecutor(Function<OperationScope, ConnectorPolicy> policies, Clock clock, int maxScopes,
                                    Environment environment) {
        this.policies = Objects.requireNonNull(policies);
        this.clock = Objects.requireNonNull(clock);
        if (maxScopes < 1) throw new IllegalArgumentException("Scope limit required");
        this.maxScopes = maxScopes;
        this.environment = Objects.requireNonNull(environment);
    }

    public ScopedOperationExecutor() { this(scope -> ConnectorPolicy.defaults(), Clock.systemUTC(), 64); }

    private synchronized Lane acquireLane(OperationScope scope) {
        if (closed) return null;
        Lane existing = lanes.get(scope);
        if (existing != null) return existing.permits.tryAcquire() ? existing : null;
        if (lanes.size() >= maxScopes) {
            // Admission and eviction share this monitor. A scope with any admitted
            // work, including work ignoring cancellation, can never be recycled.
            var idle = lanes.entrySet().stream()
                    .filter(entry -> entry.getValue().permits.availablePermits() == entry.getValue().policy.maxConcurrent())
                    .findFirst();
            if (idle.isEmpty()) return null;
            lanes.remove(idle.get().getKey());
            idle.get().getValue().pool.shutdown();
        }
        ConnectorPolicy policy = Objects.requireNonNull(policies.apply(scope));
        var pool = new ThreadPoolExecutor(policy.maxConcurrent(), policy.maxConcurrent(), 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(policy.maxConcurrent()), work -> {
                    var thread = new Thread(work, "ce-connector");
                    thread.setDaemon(true);
                    return thread;
                }, new ThreadPoolExecutor.AbortPolicy());
        pool.allowCoreThreadTimeOut(true);
        Lane lane = new Lane(policy, pool, new Semaphore(policy.maxConcurrent()));
        lane.permits.acquireUninterruptibly();
        lanes.put(scope, lane);
        return lane;
    }

    public ExternalOperationResult execute(OmsOperationRequest request, OperationSource source,
                                           Callable<ExternalObservation> operation) {
        Objects.requireNonNull(request);
        Objects.requireNonNull(source);
        Objects.requireNonNull(operation);
        if (!ConnectorSourceGuard.allowed(source, environment)) {
            return result(request, source, OperationStatus.MISCONFIGURED, null, "NONPRODUCTION_CONNECTOR_REFUSED");
        }
        Lane lane = acquireLane(request.scope());
        if (lane == null) return result(request, source, OperationStatus.UNAVAILABLE, null, "CONNECTOR_CAPACITY_UNAVAILABLE");
        int attempts = request.query() ? lane.policy.queryAttempts() : 1;
        // A permit remains occupied until the actual task exits, even if cancellation is ignored.
        var started = new AtomicBoolean();
        var cancelled = new AtomicBoolean();
        var context = MDC.getCopyOfContextMap();
        int budget = ResilienceBudget.getRemaining();
        var future = new FutureTask<ExternalObservation>(() -> {
            started.set(true);
            try {
                if (context == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(context);
                }
                ResilienceBudget.init(budget);
                for (int attempt = 0; ; attempt++) {
                    try { return Objects.requireNonNull(operation.call()); }
                    catch (ConnectorFault fault) {
                        if (cancelled.get() || !request.query() || fault.kind() != ConnectorFault.Kind.UNAVAILABLE
                                || attempt + 1 >= attempts) throw fault;
                    }
                }
            } finally {
                MDC.clear();
                ResilienceBudget.clear();
                lane.permits.release();
            }
        }) {
            @Override public void run() {
                try { super.run(); } finally { if (!started.get()) lane.permits.release(); }
            }
        };
        try {
            lane.pool.execute(future);
        } catch (RejectedExecutionException ex) {
            lane.permits.release();
            return result(request, source, OperationStatus.UNAVAILABLE, null, "CONNECTOR_BUSY_NOT_DISPATCHED");
        }
        try {
            ExternalObservation observation = future.get(lane.policy.timeout().toMillis(), TimeUnit.MILLISECONDS);
            if (request.command() instanceof OmsCommand.QueryOriginal query
                    && query.conflictsWithExternalOperationId(observation.externalOperationId())) {
                return result(request, source, OperationStatus.UNKNOWN, null, "ORIGINAL_OPERATION_MISMATCH");
            }
            return result(request, source, observation.status(), observation.externalOperationId(), observation.reasonCode());
        } catch (TimeoutException ex) {
            cancelled.set(true);
            future.cancel(true);
            return uncertain(request, source, "CONNECTOR_TIMEOUT");
        } catch (InterruptedException ex) {
            cancelled.set(true);
            future.cancel(true);
            Thread.currentThread().interrupt();
            return uncertain(request, source, "CALLER_INTERRUPTED");
        } catch (CancellationException ex) {
            return uncertain(request, source, "CONNECTOR_CANCELLED");
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof ConnectorFault fault && fault.kind() == ConnectorFault.Kind.MISCONFIGURED) {
                return result(request, source, OperationStatus.MISCONFIGURED, null, "CONNECTOR_AUTH_OR_CONFIGURATION");
            }
            return uncertain(request, source, "CONNECTOR_RESPONSE_UNCONFIRMED");
        }
    }

    private ExternalOperationResult uncertain(OmsOperationRequest request, OperationSource source, String reason) {
        return result(request, source, request.query() ? OperationStatus.UNAVAILABLE : OperationStatus.UNKNOWN, null, reason);
    }

    private ExternalOperationResult result(OmsOperationRequest request, OperationSource source, OperationStatus status,
                                            String externalId, String reason) {
        return new ExternalOperationResult(request, status, externalId, clock.instant(), source, reason);
    }

    @Override
    public synchronized void close() {
        closed = true;
        lanes.values().forEach(lane -> lane.pool.shutdownNow());
        lanes.clear();
    }
}
