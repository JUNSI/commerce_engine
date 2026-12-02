package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.nimbusds.jose.jwk.JWKSet;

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

    record Binding(TenantId tenant, Kind kind, String issuer, String audience, JWKSet keys) {
        public Binding {
            Objects.requireNonNull(tenant, "Tenant required");
            Objects.requireNonNull(kind, "Identity kind required");
            if (issuer == null || issuer.isBlank() || audience == null || audience.isBlank()) {
                throw new IllegalArgumentException("Explicit issuer and audience required");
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
