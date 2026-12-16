package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.nimbusds.jose.jwk.JWKSet;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.ReadOperation;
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
            if (!exact(subject) || operation == null || scope == null || !scope.isValid()
                    || !exact(scope.getTenantId()) || !exact(scope.getMaisonId())
                    || !exact(scope.getMarketId()) || !exact(scope.getSellingEntityId())) {
                throw new IllegalArgumentException("Exact subject, operation and selling tuple required");
            }
        }
    }

    static boolean exact(String value) {
        return value != null && !value.isBlank() && value.equals(value.strip())
                && !value.contains("*") && value.codePoints().noneMatch(Character::isISOControl);
    }

    record Binding(TenantId tenant, Kind kind, String issuer, String audience, JWKSet keys, Set<ReadGrant> reads) {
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

        public Snapshot {
            bindings = List.copyOf(bindings);
            var anchors = new HashSet<TrustAnchor>();
            for (Binding binding : bindings) {
                if (!anchors.add(new TrustAnchor(binding.issuer(), binding.audience()))) {
                    throw new IllegalArgumentException("An issuer and audience may bind only one commerce identity scope");
                }
            }
        }
    }
}
