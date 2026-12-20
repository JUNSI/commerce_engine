package com.deepcommerce.platform.policy;

import com.deepcommerce.platform.ownership.ScopeIdentifier;
import com.deepcommerce.platform.release.ReleaseManifest;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;
import com.deepcommerce.platform.release.RuntimeSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.*;

/**
 * Pure decision over a server-selected release. Never bind these inputs directly to HTTP.
 * The owner verifies the caller, pins the snapshot and supplies current Group/merchant grants.
 * Simulation has no publisher, payment, inventory or order dependencies.
 */
public final class PaymentEligibility {
    private static final ObjectMapper JSON = new ObjectMapper();
    // One cent beyond DECIMAL(18,2). Only a half-open rule may end here.
    private static final BigDecimal EXCLUSIVE_LIMIT = new BigDecimal("10000000000000000.00");

    public enum Sale { DIRECT, ASSISTED }
    public enum Source { GROUP, MAISON, CHANNEL }
    public enum Reason { ALLOWED, RULE_DENIED, NO_RULE, NOT_GRANTED, WRONG_SCOPE, WRONG_RELEASE }

    public record Route(Workspace workspace, String market, String sellingEntity, String channelType,
                        String channel, Sale sale, String merchant, String method, String currency) {
        public Route {
            Objects.requireNonNull(workspace);
            Objects.requireNonNull(sale);
            exact(market, sellingEntity, channelType, channel, merchant, method);
            if (currency == null || !currency.matches("[A-Z]{3}")) throw new IllegalArgumentException("Currency required");
        }
    }

    public record Facts(Route route, String customerType, BigDecimal amount) {
        public Facts {
            Objects.requireNonNull(route);
            exact(customerType);
            amount = money(amount);
        }
    }

    /** A capability is independently granted, enabled and available for this complete route. */
    public record Grants(String groupRevision, Set<Route> enabled) {
        public Grants {
            ReleaseManifest.digest(groupRevision);
            enabled = Set.copyOf(enabled);
        }
    }

    /** Effective rules after inheritance. A Maison rule cannot add a missing Group/merchant capability. */
    public record Rule(String id, Source source, Route route, String customerType,
                       BigDecimal fromInclusive, BigDecimal untilExclusive, boolean allow) {
        public Rule {
            exact(id, customerType);
            Objects.requireNonNull(source);
            Objects.requireNonNull(route);
            fromInclusive = money(fromInclusive);
            untilExclusive = untilExclusive != null && untilExclusive.compareTo(EXCLUSIVE_LIMIT) == 0
                    ? EXCLUSIVE_LIMIT : money(untilExclusive);
            if (fromInclusive.compareTo(untilExclusive) >= 0) throw new IllegalArgumentException("Empty amount interval");
        }
    }

    private record Selector(Route route, String customerType) {}
    public record Rules(Workspace workspace, List<Rule> rules) {
        public Rules {
            Objects.requireNonNull(workspace);
            rules = List.copyOf(rules);
            var ids = new HashSet<String>();
            var groups = new HashMap<Selector, List<Rule>>();
            for (var rule : rules) {
                if (!workspace.equals(rule.route().workspace()) || !ids.add(rule.id())) {
                    throw new IllegalArgumentException("Foreign workspace or duplicate policy ID");
                }
                groups.computeIfAbsent(new Selector(rule.route(), rule.customerType()), k -> new ArrayList<>()).add(rule);
            }
            for (var group : groups.values()) {
                group.sort(Comparator.comparing(Rule::fromInclusive));
                for (int i = 1; i < group.size(); i++) {
                    if (group.get(i - 1).untilExclusive().compareTo(group.get(i).fromInclusive()) > 0) {
                        throw new IllegalArgumentException("Overlapping payment rules");
                    }
                }
            }
        }

        public byte[] encode() {
            try {
                return JSON.writeValueAsBytes(this);
            } catch (IOException e) {
                throw new IllegalStateException("Cannot encode payment rules", e);
            }
        }

        private static Rules decode(byte[] bytes) {
            try {
                var decoded = JSON.readValue(bytes, Rules.class);
                if (decoded == null || !Arrays.equals(bytes, decoded.encode())) {
                    throw new IllegalArgumentException("Noncanonical payment rules");
                }
                return decoded;
            } catch (IOException e) {
                throw new IllegalArgumentException("Invalid payment rules", e);
            }
        }
    }

    public record Decision(String version, Reason reason, String policyId, Source source) {
        public boolean eligible() { return reason == Reason.ALLOWED; }
    }

    public record Draft(long id, long revision, String baseline, Rules rules) {
        public Draft {
            if (id <= 0 || revision < 0) throw new IllegalArgumentException("Invalid draft reference");
            ReleaseManifest.digest(baseline);
            Objects.requireNonNull(rules);
        }
    }
    public record Comparison(Decision live, Decision draft) {}

    private final String releaseId;
    private final String groupRevision;
    private final Rules live;

    /** Requires a snapshot obtained via authorized pin/resume, never merely prepared bytes. */
    public PaymentEligibility(RuntimeSnapshot pinned) {
        var manifest = pinned.manifest();
        releaseId = manifest.releaseId();
        groupRevision = manifest.groupRevision();
        live = Rules.decode(pinned.rules());
        if (!manifest.workspace().equals(live.workspace())) throw new IllegalArgumentException("Wrong rules workspace");
    }

    public Decision decide(String orderRelease, Facts facts, Grants grants) {
        if (!live.workspace().equals(facts.route().workspace())) return denied(null, Reason.WRONG_SCOPE);
        if (!releaseId.equals(orderRelease)) return denied(null, Reason.WRONG_RELEASE);
        return evaluate(live, releaseId, facts, grants);
    }

    public Comparison compare(Draft draft, Facts facts, Grants grants) {
        if (!live.workspace().equals(draft.rules().workspace()) || !live.workspace().equals(facts.route().workspace())
                || !releaseId.equals(draft.baseline())) throw new IllegalArgumentException("Draft scope or baseline mismatch");
        return new Comparison(decide(releaseId, facts, grants),
                evaluate(draft.rules(), "draft/" + draft.id() + "/" + draft.revision(), facts, grants));
    }

    private Decision evaluate(Rules rules, String version, Facts facts, Grants grants) {
        if (grants == null || !groupRevision.equals(grants.groupRevision()) || !grants.enabled().contains(facts.route())) {
            return denied(version, Reason.NOT_GRANTED);
        }
        for (var rule : rules.rules()) {
            if (rule.route().equals(facts.route()) && rule.customerType().equals(facts.customerType())
                    && facts.amount().compareTo(rule.fromInclusive()) >= 0
                    && facts.amount().compareTo(rule.untilExclusive()) < 0) {
                return new Decision(version, rule.allow() ? Reason.ALLOWED : Reason.RULE_DENIED, rule.id(), rule.source());
            }
        }
        return denied(version, Reason.NO_RULE);
    }

    private static Decision denied(String version, Reason reason) {
        return new Decision(version, reason, null, null);
    }

    private static void exact(String... fields) {
        for (String value : fields) {
            if (!ScopeIdentifier.isExact(value)) throw new IllegalArgumentException("Exact policy identifier required");
        }
    }

    private static BigDecimal money(BigDecimal value) {
        if (value == null || value.signum() <= 0 || value.stripTrailingZeros().scale() > 2
                || (long) value.precision() - value.scale() > 16) throw new IllegalArgumentException("Invalid payment amount");
        return value.setScale(2);
    }
}
