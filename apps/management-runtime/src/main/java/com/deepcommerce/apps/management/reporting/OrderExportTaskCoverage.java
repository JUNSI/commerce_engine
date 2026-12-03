package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Scopes explicitly configured to have only Commerce order CSV export tasks. */
@Component
class OrderExportTaskCoverage {
    private final Set<TransactionScope> completeScopes;

    OrderExportTaskCoverage(Environment environment) {
        completeScopes = load(environment);
    }

    boolean covers(TransactionScope scope) {
        return completeScopes.contains(scope);
    }

    private static Set<TransactionScope> load(Environment environment) {
        try {
            return Binder.get(environment).bind("ce.order-export.public-metadata.complete-export-scopes",
                            Bindable.listOf(ScopeProperties.class)).orElse(List.of()).stream()
                    .map(ScopeProperties::scope).collect(Collectors.toUnmodifiableSet());
        } catch (RuntimeException invalid) {
            return Set.of();
        }
    }

    record ScopeProperties(String tenant, String maison, String market, String seller) {
        TransactionScope scope() {
            return new TransactionScope(new TenantId(tenant), new MaisonId(maison), new MarketId(market),
                    new SellingLegalEntityId(seller));
        }
    }
}
