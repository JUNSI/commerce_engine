package com.deepcommerce.continuity;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Safe to present to a scoped caller. No acceptance, stock allocation or payment receipt is implied. */
public record Decision(Outcome outcome, Reason reason, Set<Action> allowedActions, Trace trace) {
    public enum Outcome { ALLOW, ALLOW_WITH_LIMIT, PENDING, DENY }
    public enum Action { DISPLAY_LIVE, DISPLAY_CACHED, KEEP_INPUT, SAVE_BASKET, REQUEST_CONFIRMATION, QUERY_ORIGINAL }
    public enum Reason { CONFIRMED, REFUSED, OUT_OF_STOCK, AUTHORIZATION_ERROR, CONFIGURATION_ERROR,
        UNKNOWN_RESULT, RISK_REVIEW, TIMEOUT, UNAVAILABLE, INVALID_EVIDENCE, POLICY_UNAVAILABLE,
        OUTSIDE_LIMIT, CACHE_UNUSABLE, DISPLAY_ONLY, BASKET_ONLY, NO_STOCK_PROMISE }

    /** Opaque references for the caller's transactional trace. Never include credentials or provider messages. */
    public record Trace(UUID reference, ContinuityPolicy.Operation operation, String releaseId,
                        String policyId, String source, DecisionService.Result result, Instant evaluatedAt,
                        UUID evidenceId, UUID cacheId) {}

    public Decision { allowedActions = Set.copyOf(allowedActions); }
}
