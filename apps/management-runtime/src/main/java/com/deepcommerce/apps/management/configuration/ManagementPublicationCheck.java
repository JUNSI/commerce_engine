package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.configuration.application.service.ApprovalAuthority.Publication;
import com.deepcommerce.configuration.application.service.ApprovalPublicationCheck;
import com.deepcommerce.configuration.application.service.ApprovalService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Keep the proxied approval service and its mandatory transaction on the publication path. */
@Component
@Profile("management-api & !management-worker")
@ConditionalOnProperty(name = {"ce.configuration-drafts.http.enabled", "ce.configuration-drafts.approvals.enabled",
        "ce.management.release.enabled"}, havingValue = "true")
final class ManagementPublicationCheck implements ApprovalPublicationCheck {
    private final ApprovalService approvals;

    ManagementPublicationCheck(ObjectProvider<ApprovalService> services) {
        var candidates = services.stream().limit(2).toList();
        if (candidates.size() != 1) throw new IllegalStateException("One Management approval service is required");
        approvals = candidates.get(0);
    }

    @Override
    public void requirePublishable(String authorization, Publication candidate) {
        approvals.requirePublishable(authorization, candidate);
    }
}
