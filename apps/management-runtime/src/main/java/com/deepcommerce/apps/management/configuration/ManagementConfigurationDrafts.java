package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnership;
import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnershipRepository;
import com.deepcommerce.configuration.domain.ownership.ConfigurationDraftScope;
import com.deepcommerce.configuration.domain.repository.ConfigEntryRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Owns tenant draft access in the Management application. */
@Service
public class ManagementConfigurationDrafts {
    private static final String VIEW = "sc:config:view";
    private static final String EDIT = "sc:config:edit";

    private final VerifiedAdminIdentityClient identities;
    private final ObjectProvider<ConfigurationDraftAssignments> assignments;
    private final ConfigEntryRepository entries;
    private final ConfigEntryOwnershipRepository ownership;
    private final TransactionTemplate writes;

    public ManagementConfigurationDrafts(VerifiedAdminIdentityClient identities,
            ObjectProvider<ConfigurationDraftAssignments> assignments, ConfigEntryRepository entries,
            ConfigEntryOwnershipRepository ownership, PlatformTransactionManager transactionManager) {
        this.identities = identities;
        this.assignments = assignments;
        this.entries = entries;
        this.ownership = ownership;
        this.writes = new TransactionTemplate(transactionManager);
    }

    public ConfigEntry findDraft(String authorization, ConfigurationDraftScope scope, String key) {
        requireGrant(authorization, scope, VIEW);
        return ownership.findDraft(scope.tenant().value(), scope.maison().value(), key)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    public Page<ConfigEntry> pageDrafts(String authorization, ConfigurationDraftScope scope, Pageable page) {
        requireGrant(authorization, scope, VIEW);
        return ownership.pageDrafts(scope.tenant().value(), scope.maison().value(), page);
    }

    public ConfigEntry createDraft(String authorization, ConfigurationDraftScope scope, String key,
            String value, String description) {
        requireGrant(authorization, scope, EDIT);
        if (key == null || key.isBlank() || !key.equals(key.strip())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        validateLength(key);
        validateLength(value);
        validateLength(description);
        return writes.execute(status -> {
            var entry = new ConfigEntry();
            entry.setConfigKey(key);
            entry.setConfigValue(value);
            entry.setScope("TENANT");
            entry.setDescription(description);
            var saved = entries.save(entry);
            ownership.save(new ConfigEntryOwnership(saved.getId(), scope, key));
            return saved;
        });
    }

    public ConfigEntry updateDraft(String authorization, ConfigurationDraftScope scope, long entryId,
            String value, String description) {
        requireGrant(authorization, scope, EDIT);
        validateLength(value);
        validateLength(description);
        return writes.execute(status -> {
            var draft = ownership.lockDraft(scope.tenant().value(), scope.maison().value(), entryId)
                    .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
            draft.setConfigValue(value);
            draft.setDescription(description);
            return draft;
        });
    }

    private void requireGrant(String authorization, ConfigurationDraftScope scope, String permission) {
        var caller = identities.authenticate(authorization);
        if (scope == null || !caller.hasPermission(permission)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var source = assignments.getIfUnique();
        if (source == null) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
        var grants = source.activeSnapshot()
                .orElseThrow(() -> new DcException(DcErrorCode.INTERNAL_ERROR, true));
        if (!grants.allows(caller.getUserId(), scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
    }

    private static void validateLength(String value) {
        if (value != null && value.codePointCount(0, value.length()) > 255) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
    }
}
