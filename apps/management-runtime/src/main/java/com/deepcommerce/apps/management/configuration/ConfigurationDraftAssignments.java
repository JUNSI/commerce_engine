package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.configuration.domain.ownership.ConfigurationDraftScope;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Deployment-supplied authorization based on the verified admin authority's subject. */
public interface ConfigurationDraftAssignments {
    Optional<Snapshot> activeSnapshot();

    /** A primary bean cannot resolve conflicting authorization or validation sources. */
    static <T> T requireSingle(ObjectProvider<T> sources) {
        var candidates = sources.stream().limit(2).toList();
        if (candidates.size() != 1) throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        return candidates.get(0);
    }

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
