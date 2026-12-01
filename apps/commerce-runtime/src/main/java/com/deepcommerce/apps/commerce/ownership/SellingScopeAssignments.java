package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Optional;
import java.util.Set;

/** Supplies the immutable selling assignments of the active, approved configuration. */
@FunctionalInterface
public interface SellingScopeAssignments {
    Optional<Snapshot> activeSnapshot();

    record Snapshot(Set<TransactionScope> assignments) {
        public Snapshot {
            assignments = Set.copyOf(assignments);
        }

        boolean contains(TransactionScope scope) {
            return assignments.contains(scope);
        }
    }
}
