package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.nimbusds.jose.jwk.JWKSet;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.ReadOperation;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteOperation;
import java.util.HashMap;
import java.util.Set;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;

/** Trusted deployment integration for current commerce identity bindings and token status. */
public interface CommerceIdentitySource {
    Optional<Snapshot> activeSnapshot();

    /** Check the verified bearer against the same authority without logging or retaining it. */
    TokenStatus status(Binding binding, String authorization, String verifiedSubject);

    enum TokenStatus {
        ACTIVE, REVOKED, UNAVAILABLE
    }

    record ReadGrant(String subject, ReadOperation operation, TransactionScope scope) {
        public ReadGrant {
            requireGrant(subject, operation, scope);
        }
    }

    record WriteGrant(String subject, WriteOperation operation, TransactionScope scope, Long customerId) {
        public WriteGrant {
            requireGrant(subject, operation, scope);
            if (customerId != null && customerId <= 0) throw new IllegalArgumentException("Invalid customer ID");
        }
    }

    private static void requireGrant(String subject, Enum<?> operation, TransactionScope scope) {
        if (!exact(subject) || operation == null || scope == null || !scope.isValid()
                || !exact(scope.getTenantId()) || !exact(scope.getMaisonId())
                || !exact(scope.getMarketId()) || !exact(scope.getSellingEntityId())) {
            throw new IllegalArgumentException("Exact subject, operation and selling tuple required");
        }
    }

    static boolean exact(String value) {
        return value != null && !value.isBlank() && value.equals(value.strip())
                && !value.contains("*") && value.codePoints().noneMatch(Character::isISOControl);
    }

    record Binding(TenantId tenant, Kind kind, String issuer, String audience, JWKSet keys,
                   Set<ReadGrant> reads, Set<WriteGrant> writes) {
        public Binding(TenantId tenant, Kind kind, String issuer, String audience, JWKSet keys, Set<ReadGrant> reads) {
            this(tenant, kind, issuer, audience, keys, reads, Set.of());
        }

        public Binding(TenantId tenant, Kind kind, String issuer, String audience, JWKSet keys) {
            this(tenant, kind, issuer, audience, keys, Set.of());
        }

        public Binding {
            Objects.requireNonNull(tenant, "Tenant required");
            Objects.requireNonNull(kind, "Identity kind required");
            if (!exact(issuer) || !exact(audience) || !exact(tenant.value())) {
                throw new IllegalArgumentException("Explicit issuer and audience required");
            }
            reads = Set.copyOf(reads);
            if (reads.stream().anyMatch(grant -> !tenant.equals(grant.scope().tenantId()))) {
                throw new IllegalArgumentException("Read grant belongs to another tenant");
            }
            writes = Set.copyOf(writes);
            for (var grant : writes) {
                if (grant.operation() == WriteOperation.ORDER_SEARCH_REPLAY && kind != Kind.SERVICE) {
                    throw new IllegalArgumentException("Only services can receive search replay grants");
                }
                if (!tenant.equals(grant.scope().tenantId()) || (kind == Kind.CUSTOMER) != (grant.customerId() != null)) {
                    throw new IllegalArgumentException("Write grant must match the tenant and identity kind");
                }
            }
            Objects.requireNonNull(keys, "Verification keys required");
            keys = keys.toPublicJWKSet();
            if (keys.isEmpty()) {
                throw new IllegalArgumentException("At least one public verification key required");
            }
        }
    }

    record Snapshot(List<Binding> bindings) {
        private record TrustAnchor(String issuer, String audience) {
        }

        private record CustomerKey(TenantId tenant, String issuer, String subject) {}

        public Snapshot {
            bindings = List.copyOf(bindings);
            var anchors = new HashSet<TrustAnchor>();
            var customers = new HashMap<CustomerKey, Long>();
            for (Binding binding : bindings) {
                if (binding.kind() == Kind.CUSTOMER) {
                    for (var grant : binding.writes()) {
                        var key = new CustomerKey(binding.tenant(), binding.issuer(), grant.subject());
                        var previous = customers.putIfAbsent(key, grant.customerId());
                        if (previous != null && !previous.equals(grant.customerId())) {
                            throw new IllegalArgumentException("Conflicting customer mapping across write grants");
                        }
                    }
                }
                if (!anchors.add(new TrustAnchor(binding.issuer(), binding.audience()))) {
                    throw new IllegalArgumentException("An issuer and audience may bind only one commerce identity scope");
                }
            }
        }
    }
}
