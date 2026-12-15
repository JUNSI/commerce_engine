package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.configuration.domain.ownership.ConfigurationDraftScope;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Deployment-supplied authorization based on the verified admin authority's subject. */
public interface ConfigurationDraftAssignments {
    Optional<Snapshot> activeSnapshot();

    record Grant(String subject, ConfigurationDraftScope scope) {
        public Grant {
            if (subject == null || subject.isBlank()) {
                throw new IllegalArgumentException("Verified subject is required");
            }
            Objects.requireNonNull(scope, "scope");
        }
    }

    record Snapshot(Set<Grant> grants) {
        public Snapshot {
            grants = Set.copyOf(grants);
        }

        boolean allows(String subject, ConfigurationDraftScope scope) {
            return grants.contains(new Grant(subject, scope));
        }
    }
}
