package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.configuration.application.service.ApprovalAuthority.Delegation;
import com.deepcommerce.configuration.application.service.ApprovalAuthority.Operation;
import com.deepcommerce.configuration.application.service.ApprovalAuthority.Stage;
import com.deepcommerce.configuration.domain.ownership.ConfigurationDraftScope;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The release owner locks the active baseline in the current transaction and supplies the
 * validation result for this exact revision. Absence must never imply an initial release.
 */
public interface ConfigurationReviewSource {
    record Target(ConfigurationDraftScope scope, long id, String key, long version, String contentSha256) {}

    record Grant(String subject, Operation operation, String role, Set<Delegation> delegates) {
        public Grant { delegates = Set.copyOf(delegates); }
    }

    record Review(Target target, String liveBaseline, String validatedBaseline, boolean valid,
                  String validationSha256, String chain, List<Stage> stages, Set<Grant> grants) {
        public Review {
            stages = List.copyOf(stages);
            grants = Set.copyOf(grants);
        }
    }

    Optional<Review> lockCurrent(Target target);
}
