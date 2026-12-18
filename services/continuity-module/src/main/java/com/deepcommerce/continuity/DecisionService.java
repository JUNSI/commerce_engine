package com.deepcommerce.continuity;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.deepcommerce.continuity.ContinuityPolicy.*;
import static com.deepcommerce.continuity.Decision.*;
import static com.deepcommerce.continuity.Decision.Action.*;
import static com.deepcommerce.continuity.Decision.Outcome.*;
import static com.deepcommerce.continuity.Decision.Reason.*;

/** Pure Commerce decision. Authentication, snapshot verification and trace persistence belong to the caller. */
public final class DecisionService {
    public enum Result { CONFIRMED, REFUSED, OUT_OF_STOCK, AUTHORIZATION_ERROR, CONFIGURATION_ERROR,
        UNKNOWN, REVIEW, TIMEOUT, UNAVAILABLE }

    public record Request(UUID reference, Scope scope, Operation operation, String releaseId,
                          BigDecimal amount, int quantity) {
        public Request {
            Objects.requireNonNull(reference);
            Objects.requireNonNull(scope);
            Objects.requireNonNull(operation);
            release(releaseId);
            if (amount.signum() < 0 || quantity <= 0) throw new IllegalArgumentException("Invalid transaction facts");
        }
        @Override public String toString() { return "Request[redacted]"; }
    }

    /** An opaque ID identifies the immutable source observation and its version in the transaction trace. */
    public record Evidence(UUID id, Request request, String source, Result result,
                           Instant observedAt, Instant expiresAt) {
        public Evidence {
            Objects.requireNonNull(id);
            Objects.requireNonNull(request);
            Objects.requireNonNull(result);
            exact(source);
            if (!observedAt.isBefore(expiresAt)) throw new IllegalArgumentException("Invalid observation window");
        }
    }

    public Decision decide(ContinuityPolicy policy, Request request, Evidence current, Evidence cached, Instant now) {
        Objects.requireNonNull(request);
        Objects.requireNonNull(now);
        if (policy == null || !policy.scope().equals(request.scope()) || policy.operation() != request.operation()
                || !policy.releaseId().equals(request.releaseId()) || now.isBefore(policy.validFrom())
                || !now.isBefore(policy.expiresAt())) {
            return new Decision(DENY, POLICY_UNAVAILABLE, Set.of(),
                    new Trace(request.reference(), request.operation(), request.releaseId(), null, null, null, now, null, null));
        }
        if (current == null || !current.request().equals(request) || !current.source().equals(policy.source())
                || !fresh(current, now, policy.maximumAge())) {
            return new Decision(DENY, INVALID_EVIDENCE, Set.of(),
                    new Trace(request.reference(), request.operation(), request.releaseId(), policy.policyId(),
                            policy.source(), null, now, null, null));
        }
        var trace = new Trace(request.reference(), request.operation(), request.releaseId(), policy.policyId(),
                policy.source(), current.result(), now, current.id(), null);
        return switch (current.result()) {
            case AUTHORIZATION_ERROR -> new Decision(DENY, AUTHORIZATION_ERROR, Set.of(), trace);
            case CONFIGURATION_ERROR -> new Decision(DENY, CONFIGURATION_ERROR, Set.of(), trace);
            case REFUSED -> new Decision(DENY, REFUSED, Set.of(), trace);
            case OUT_OF_STOCK -> new Decision(DENY, OUT_OF_STOCK, Set.of(KEEP_INPUT), trace);
            case REVIEW -> request.operation() == Operation.RISK_CHECK
                    ? new Decision(PENDING, RISK_REVIEW, Set.of(QUERY_ORIGINAL), trace)
                    : new Decision(DENY, INVALID_EVIDENCE, Set.of(), trace);
            case UNKNOWN -> new Decision(PENDING, UNKNOWN_RESULT, Set.of(QUERY_ORIGINAL), trace);
            case CONFIRMED -> new Decision(ALLOW, CONFIRMED,
                    request.operation() == Operation.BROWSE_STOCK ? Set.of(DISPLAY_LIVE) : Set.of(), trace);
            case TIMEOUT, UNAVAILABLE -> fallback(policy, request, current, cached, trace);
        };
    }

    private Decision fallback(ContinuityPolicy policy, Request request, Evidence current, Evidence cached, Trace trace) {
        Reason reason = current.result() == Result.TIMEOUT ? TIMEOUT : UNAVAILABLE;
        // A payment timeout may have occurred after the provider accepted the command.
        if (request.operation() == Operation.PAYMENT || request.operation() == Operation.RISK_CHECK) {
            return new Decision(PENDING, reason, Set.of(QUERY_ORIGINAL), trace);
        }
        if (request.amount().compareTo(policy.maximumAmount()) > 0 || request.quantity() > policy.maximumQuantity()) {
            return new Decision(DENY, OUTSIDE_LIMIT, Set.of(KEEP_INPUT), trace);
        }
        return switch (policy.mode()) {
            case STRICT -> new Decision(DENY, reason, Set.of(KEEP_INPUT), trace);
            case SAVE_BASKET -> new Decision(PENDING, BASKET_ONLY, Set.of(KEEP_INPUT, SAVE_BASKET), trace);
            case REQUEST_CONFIRMATION -> new Decision(PENDING, NO_STOCK_PROMISE,
                    Set.of(KEEP_INPUT, REQUEST_CONFIRMATION), trace);
            case CACHED_DISPLAY -> {
                if (cached == null || !request.equals(cached.request()) || !policy.source().equals(cached.source())
                        || cached.result() != Result.CONFIRMED || cached.id().equals(current.id())
                        || cached.observedAt().isAfter(current.observedAt())
                        || !fresh(cached, trace.evaluatedAt(), policy.maximumAge())) {
                    yield new Decision(DENY, CACHE_UNUSABLE, Set.of(KEEP_INPUT), trace);
                }
                yield new Decision(ALLOW_WITH_LIMIT, DISPLAY_ONLY, Set.of(DISPLAY_CACHED),
                        new Trace(trace.reference(), trace.operation(), trace.releaseId(), trace.policyId(),
                                trace.source(), trace.result(), trace.evaluatedAt(), trace.evidenceId(), cached.id()));
            }
        };
    }

    private static boolean fresh(Evidence evidence, Instant now, Duration maxAge) {
        return !now.isBefore(evidence.observedAt()) && now.isBefore(evidence.expiresAt())
                && Duration.between(evidence.observedAt(), now).compareTo(maxAge) < 0;
    }
}
