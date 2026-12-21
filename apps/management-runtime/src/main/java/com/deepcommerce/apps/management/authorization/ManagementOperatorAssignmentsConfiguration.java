package com.deepcommerce.apps.management.authorization;

import com.deepcommerce.apps.management.configuration.ConfigurationDraftAssignments;
import com.deepcommerce.apps.management.orders.AdminOrderReadAssignments;
import com.deepcommerce.apps.management.reporting.OrderExportReadAssignments;
import com.deepcommerce.configuration.domain.ownership.ConfigurationDraftScope;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.handler.NoUnboundElementsBindHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** Opt-in assignment sources for the one configured, online-verified admin identity authority. */
@Configuration(proxyBeanMethods = false)
class ManagementOperatorAssignmentsConfiguration {
    private static final Logger log = LoggerFactory.getLogger(ManagementOperatorAssignmentsConfiguration.class);
    private static final String PREFIX = "ce.management.operator-assignments.";
    private static final String WORKSPACES = PREFIX + "workspaces";
    private static final String DRAFTS = PREFIX + "drafts";
    private static final String ORDER_READ = PREFIX + "order-read";
    private static final String ORDER_EXPORT = PREFIX + "order-export";

    record WorkspaceGrant(String subject, String workspaceId, String tenant, String maison, String market, String seller) {
        WorkspaceGrant validated() {
            if (!com.deepcommerce.platform.ownership.ScopeIdentifier.isExact(workspaceId)) {
                throw new IllegalArgumentException("Exact workspace ID required");
            }
            new SellingScopeGrant(subject, tenant, maison, market, seller).assignment();
            return this;
        }
    }

    record WorkspaceAssignments(Optional<Set<WorkspaceGrant>> grants) {}

    @Bean
    @ConditionalOnProperty(prefix = WORKSPACES, name = "enabled", havingValue = "true")
    WorkspaceAssignments deployedWorkspaceAssignments(Environment environment) {
        return new WorkspaceAssignments(load(environment, WORKSPACES, WorkspaceGrant.class, WorkspaceGrant::validated));
    }

    @Bean
    @ConditionalOnProperty(prefix = DRAFTS, name = "enabled", havingValue = "true")
    ConfigurationDraftAssignments deployedDraftAssignments(Environment environment) {
        var snapshot = load(environment, DRAFTS, DraftGrant.class, DraftGrant::assignment)
                .map(ConfigurationDraftAssignments.Snapshot::new);
        return () -> snapshot;
    }

    @Bean
    @ConditionalOnProperty(prefix = ORDER_READ, name = "enabled", havingValue = "true")
    AdminOrderReadAssignments deployedOrderReadAssignments(Environment environment) {
        var assignments = load(environment, ORDER_READ, SellingScopeGrant.class, SellingScopeGrant::assignment);
        return (subject, scope) -> assignments.map(grants -> grants.contains(new OperatorScope(subject, scope)));
    }

    @Bean
    @ConditionalOnProperty(prefix = ORDER_EXPORT, name = "enabled", havingValue = "true")
    OrderExportReadAssignments deployedOrderExportAssignments(Environment environment) {
        var snapshot = load(environment, ORDER_EXPORT, SellingScopeGrant.class, grant -> {
            var assignment = grant.assignment();
            return new OrderExportReadAssignments.Grant(assignment.subject(), assignment.scope());
        }).map(OrderExportReadAssignments.Snapshot::new);
        return () -> snapshot;
    }

    private static <T, R> Optional<Set<R>> load(Environment environment, String prefix, Class<T> type,
                                                Function<T, R> toAssignment) {
        try {
            var handler = new NoUnboundElementsBindHandler(BindHandler.DEFAULT);
            List<T> entries = Binder.get(environment).bind(prefix + ".grants", Bindable.listOf(type), handler)
                    .orElseGet(List::of);
            if (!entries.isEmpty()) {
                var assignments = new HashSet<R>();
                for (T entry : entries) {
                    if (entry == null || !assignments.add(toAssignment.apply(entry))) {
                        throw new IllegalArgumentException("Incomplete or duplicate Management assignment");
                    }
                }
                return Optional.of(Set.copyOf(assignments));
            }
        } catch (BindException | IllegalArgumentException invalid) {
            // Discard the capability's entire snapshot, including any otherwise valid grants.
        }
        log.warn("Management assignment source {} is unavailable due to missing or invalid grants", prefix);
        return Optional.empty();
    }

    private static String exact(String value) {
        if (value == null || value.isBlank() || !value.equals(value.strip()) || "*".equals(value)
                || value.length() > 1024 || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("An exact Management assignment identifier is required");
        }
        return value;
    }

    record DraftGrant(String subject, String tenant, String maison) {
        ConfigurationDraftAssignments.Grant assignment() {
            return new ConfigurationDraftAssignments.Grant(exact(subject),
                    new ConfigurationDraftScope(new TenantId(exact(tenant)), new MaisonId(exact(maison))));
        }
    }

    record SellingScopeGrant(String subject, String tenant, String maison, String market, String seller) {
        OperatorScope assignment() {
            return new OperatorScope(exact(subject), new TransactionScope(new TenantId(exact(tenant)),
                    new MaisonId(exact(maison)), new MarketId(exact(market)), new SellingLegalEntityId(exact(seller))));
        }
    }

    private record OperatorScope(String subject, TransactionScope scope) {}
}
