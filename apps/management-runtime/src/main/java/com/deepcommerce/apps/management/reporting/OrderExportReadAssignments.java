package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Trusted business assignments from the same admin identity authority. */
public interface OrderExportReadAssignments {
    Optional<Snapshot> activeSnapshot();

    record Grant(String subject, TransactionScope scope) {
        public Grant {
            if (subject == null || subject.isBlank()) {
                throw new IllegalArgumentException("Verified operator subject is required");
            }
            Objects.requireNonNull(scope, "scope");
        }
    }

    record Snapshot(Set<Grant> grants) {
        public Snapshot {
            grants = Set.copyOf(grants);
        }

        boolean allows(String subject, TransactionScope scope) {
            return grants.contains(new Grant(subject, scope));
        }
    }
}
