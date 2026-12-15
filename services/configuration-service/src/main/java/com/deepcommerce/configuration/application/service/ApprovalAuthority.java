package com.deepcommerce.configuration.application.service;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Management supplies this port. Authenticate online, authorize the exact operation and workspace,
 * then lock the scoped draft and its live baseline until the caller's transaction completes.
 * Never populate these facts from request DTOs. Subjects must be canonical IdP identifiers.
 */
public interface ApprovalAuthority {
    enum Operation { SUBMIT, APPROVE, REJECT, DELEGATE, PUBLISH }

    Optional<Access> authorizeAndLock(String authorization, long draftId, Operation operation);

    record Stage(String role, String assignee, int timeoutHours) {}

    record Revision(long draftId, String tenant, String maison, long draftVersion, String contentSha256,
                    String baseline, String validationSha256, boolean valid, String chain, List<Stage> stages) {
        public Revision { stages = List.copyOf(stages); }
    }

    /** Delegation grants are specific to the verified delegator, workspace, draft and role. */
    record Delegation(String subject, String role) {}

    record Access(String subject, Set<String> roles, Set<Delegation> delegates, Revision revision) {
        public Access {
            roles = Set.copyOf(roles);
            delegates = Set.copyOf(delegates);
        }
    }
}
