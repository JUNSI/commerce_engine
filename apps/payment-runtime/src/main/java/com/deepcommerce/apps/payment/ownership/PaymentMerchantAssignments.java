package com.deepcommerce.apps.payment.ownership;

import com.deepcommerce.payment.domain.ownership.PaymentMerchantId;
import com.deepcommerce.platform.ownership.TransactionScope;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Supplies the immutable merchant assignments of the active, approved configuration. */
@FunctionalInterface
public interface PaymentMerchantAssignments {
    Optional<Snapshot> activeSnapshot();

    record Snapshot(Set<Assignment> assignments) {
        public Snapshot {
            assignments = Set.copyOf(assignments);
        }

        boolean contains(Assignment assignment) {
            return assignments.contains(assignment);
        }
    }

    record Assignment(TransactionScope scope, PaymentMerchantId merchantId) {
        public Assignment {
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(merchantId, "merchantId");
        }
    }
}
