package com.deepcommerce.configuration.domain.ownership;

import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;

import java.util.Objects;

/** The owner of a tenant configuration draft. */
public record ConfigurationDraftScope(TenantId tenant, MaisonId maison) {
    public ConfigurationDraftScope {
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(maison, "maison");
    }
}
