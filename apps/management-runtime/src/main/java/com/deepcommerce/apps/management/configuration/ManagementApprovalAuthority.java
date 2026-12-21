package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.apps.management.configuration.ConfigurationReviewSource.Target;
import com.deepcommerce.configuration.application.service.ReviewBaseline;
import com.deepcommerce.configuration.application.service.ApprovalAuthority;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnershipRepository;
import com.deepcommerce.configuration.domain.ownership.ConfigurationDraftScope;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;

class ManagementApprovalAuthority implements ApprovalAuthority {
    private final VerifiedAdminIdentityClient identities;
    private final ObjectProvider<ConfigurationDraftAssignments> assignments;
    private final ConfigEntryOwnershipRepository ownership;
    private final ObjectProvider<ConfigurationReviewSource> reviews;
    private final ObjectProvider<ReviewBaseline> baselines;

    ManagementApprovalAuthority(VerifiedAdminIdentityClient identities,
            ObjectProvider<ConfigurationDraftAssignments> assignments, ConfigEntryOwnershipRepository ownership,
            ObjectProvider<ConfigurationReviewSource> reviews, ObjectProvider<ReviewBaseline> baselines) {
        this.identities = identities;
        this.assignments = assignments;
        this.ownership = ownership;
        this.reviews = reviews;
        this.baselines = baselines;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Access> authorizeAndLock(String authorization, long draftId, Operation action) {
        var caller = identities.authenticate(authorization);
        var active = caller.getActiveTransactionScope();
        var subject = caller.getUserId();
        String permission = switch (action) {
            case SUBMIT, PUBLISH -> "sc:config:edit";
            case APPROVE, REJECT, DELEGATE -> "sc:config:view";
        };
        if (active == null || subject == null || subject.isBlank() || !caller.hasPermission(permission)) {
            return Optional.empty();
        }
        var scope = new ConfigurationDraftScope(active.tenantId(), active.maisonId());
        var grants = ConfigurationDraftAssignments.requireSingle(assignments);
        if (!grants.activeSnapshot().orElseThrow(ManagementApprovalAuthority::unavailable).allows(subject, scope)) {
            return Optional.empty();
        }
        var source = ConfigurationDraftAssignments.requireSingle(reviews);
        var baseline = ConfigurationDraftAssignments.requireSingle(baselines);
        var draft = ownership.lockDraft(scope.tenant().value(), scope.maison().value(), draftId)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
        var target = new Target(scope, draftId, draft.getConfigKey(), draft.getVersion(), digest(draft));
        // Keep the release lock order: scoped draft, workspace head, then validation evidence.
        String live = baseline.lockReviewBaseline(scope.tenant().value(), scope.maison().value());
        if (live == null || live.isBlank()) throw unavailable();
        var review = source.lockCurrent(target).orElseThrow(ManagementApprovalAuthority::unavailable);
        if (!target.equals(review.target()) || !review.valid() || !live.equals(review.validatedBaseline())) {
            throw new DcException(DcErrorCode.CONFLICT);
        }
        var matching = review.grants().stream()
                .filter(g -> subject.equals(g.subject()) && action == g.operation()
                        && g.role() != null && !g.role().isBlank() && !"*".equals(g.role())
                        && caller.getRoles().contains(g.role())).toList();
        if (matching.size() != 1) return Optional.empty();
        var grant = matching.get(0);
        var revision = new Revision(draftId, scope.tenant().value(), scope.maison().value(), draft.getVersion(),
                target.contentSha256(), live, review.validationSha256(), true,
                review.chain(), review.stages());
        return Optional.of(new Access(subject, Set.of(grant.role()),
                action == Operation.DELEGATE ? grant.delegates() : Set.of(), revision));
    }

    static String digest(ConfigEntry draft) {
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            for (String value : new String[]{"configuration-draft-v1", draft.getConfigKey(),
                    draft.getConfigValue(), draft.getDescription()}) {
                byte[] bytes = value == null ? null : value.getBytes(StandardCharsets.UTF_8);
                hash.update(ByteBuffer.allocate(4).putInt(bytes == null ? -1 : bytes.length).array());
                if (bytes != null) hash.update(bytes);
            }
            return HexFormat.of().formatHex(hash.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static DcException unavailable() {
        return new DcException(DcErrorCode.INTERNAL_ERROR, true);
    }
}
