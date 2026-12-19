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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class ManagementOperatorAssignmentsConfigurationTest {
    private static final String DRAFTS = "ce.management.operator-assignments.drafts";
    private static final String READ = "ce.management.operator-assignments.order-read";
    private static final String EXPORT = "ce.management.operator-assignments.order-export";
    private static final TransactionScope SCOPE = scope("tenant-a", "maison-a", "cn", "seller-a");

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ManagementOperatorAssignmentsConfiguration.class);

    @Test
    void exactIdentifiersAreCheckedBeforeBuildingOrDeployingGrants() {
        String max = "𠀀".repeat(64);
        assertThat(scope(max, max, max, max).isValid()).isTrue();
        assertThat(scope("Tenant-A", "default", "CN", "seller").getTenantId()).isEqualTo("Tenant-A");
        assertThatIllegalArgumentException().isThrownBy(() -> new TenantId("default"));
        for (String invalid : new String[]{"*", "T*B", " T", "T ", "T\nB", max + "x", "x".repeat(65), "\uD800"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new TenantId(invalid));
            assertThatIllegalArgumentException().isThrownBy(() -> new MaisonId(invalid));
            assertThatIllegalArgumentException().isThrownBy(() -> new MarketId(invalid));
            assertThatIllegalArgumentException().isThrownBy(() -> new SellingLegalEntityId(invalid));
        }
        for (String tenant : new String[]{"default", "T*B"}) {
            runner.withPropertyValues(READ + ".enabled=true")
                    .withPropertyValues(sellingGrant(READ, 0, "operator", "seller-a"))
                    .withPropertyValues(sellingGrant(READ, 1, "other", "seller-b"))
                    .withPropertyValues(READ + ".grants[1].tenant=" + tenant)
                    .run(ctx -> assertThat(ctx.getBean(AdminOrderReadAssignments.class)
                            .allows("operator", SCOPE)).isEmpty());
        }
    }

    @Test
    void deploymentSourcesAreOptInPerCapability() {
        runner.withPropertyValues(READ + ".grants[0].subject=order-operator").run(context -> {
            assertThat(context).doesNotHaveBean(AdminOrderReadAssignments.class)
                    .doesNotHaveBean(ConfigurationDraftAssignments.class)
                    .doesNotHaveBean(OrderExportReadAssignments.class);
        });
        runner.withPropertyValues(READ + ".enabled=true").run(context -> {
            assertThat(context).hasSingleBean(AdminOrderReadAssignments.class)
                    .doesNotHaveBean(ConfigurationDraftAssignments.class)
                    .doesNotHaveBean(OrderExportReadAssignments.class);
            assertThat(context.getBean(AdminOrderReadAssignments.class).allows("operator", SCOPE)).isEmpty();
        });
    }

    @Test
    void capabilitiesUseSeparateExactAssignments() {
        runner.withPropertyValues(DRAFTS + ".enabled=true", READ + ".enabled=true", EXPORT + ".enabled=true",
                DRAFTS + ".grants[0].subject=draft-operator", DRAFTS + ".grants[0].tenant=tenant-a",
                DRAFTS + ".grants[0].maison=maison-a")
                .withPropertyValues(sellingGrant(READ, 0, "order-operator", "seller-a"))
                .withPropertyValues(sellingGrant(EXPORT, 0, "export-operator", "seller-a"))
                .run(context -> {
                    var drafts = context.getBean(ConfigurationDraftAssignments.class).activeSnapshot().orElseThrow();
                    assertThat(drafts.grants()).containsExactly(new ConfigurationDraftAssignments.Grant("draft-operator",
                            new ConfigurationDraftScope(SCOPE.tenantId(), SCOPE.maisonId())));
                    var exports = context.getBean(OrderExportReadAssignments.class).activeSnapshot().orElseThrow();
                    assertThat(exports.grants()).containsExactly(new OrderExportReadAssignments.Grant("export-operator", SCOPE));

                    var reads = context.getBean(AdminOrderReadAssignments.class);
                    assertThat(reads.allows("order-operator", SCOPE)).contains(true);
                    assertThat(reads.allows("Order-operator", SCOPE)).contains(false);
                    assertThat(reads.allows("export-operator", SCOPE)).contains(false);
                    for (TransactionScope other : new TransactionScope[]{
                            scope("tenant-b", "maison-a", "cn", "seller-a"),
                            scope("tenant-a", "maison-b", "cn", "seller-a"),
                            scope("tenant-a", "maison-a", "hk", "seller-a"),
                            scope("tenant-a", "maison-a", "cn", "seller-b")}) {
                        assertThat(reads.allows("order-operator", other)).contains(false);
                    }
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-seller", "wildcard", "duplicate", "unknown-field"})
    void anyInvalidRowDisablesOnlyItsCapability(String defect) {
        var configuration = runner.withPropertyValues(READ + ".enabled=true", EXPORT + ".enabled=true")
                .withPropertyValues(sellingGrant(READ, 0, "operator", "seller-a"))
                .withPropertyValues(sellingGrant(EXPORT, 0, "operator", "seller-a"));
        configuration = switch (defect) {
            case "missing-seller" -> configuration.withPropertyValues(READ + ".grants[1].subject=second");
            case "wildcard" -> configuration.withPropertyValues(sellingGrant(READ, 1, "second", "*"));
            case "duplicate" -> configuration.withPropertyValues(sellingGrant(READ, 1, "operator", "seller-a"));
            case "unknown-field" -> configuration.withPropertyValues(READ + ".grants[0].role=sys_admin");
            default -> throw new AssertionError(defect);
        };
        configuration.run(context -> {
            assertThat(context.getBean(AdminOrderReadAssignments.class).allows("operator", SCOPE)).isEmpty();
            assertThat(context.getBean(OrderExportReadAssignments.class).activeSnapshot()).isPresent();
        });
    }

    private static String[] sellingGrant(String capability, int index, String subject, String seller) {
        String entry = capability + ".grants[" + index + "].";
        return new String[]{entry + "subject=" + subject, entry + "tenant=tenant-a", entry + "maison=maison-a",
                entry + "market=cn", entry + "seller=" + seller};
    }

    private static TransactionScope scope(String tenant, String maison, String market, String seller) {
        return new TransactionScope(new TenantId(tenant), new MaisonId(maison), new MarketId(market),
                new SellingLegalEntityId(seller));
    }
}
