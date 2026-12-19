package com.deepcommerce.configuration;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.configuration.application.service.ConfigurationService;
import com.deepcommerce.configuration.adapter.grpc.ConfigEntryAdminGrpcService;
import com.deepcommerce.configuration.adapter.grpc.FeatureFlagAdminGrpcService;
import com.deepcommerce.configuration.adapter.web.ConfigurationController;
import com.deepcommerce.configuration.application.service.CanaryEvaluator;
import com.deepcommerce.configuration.domain.entity.ComplianceRule;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.deepcommerce.configuration.domain.entity.FeatureFlag;
import com.deepcommerce.proto.configuration.GetConfigEntryRequest;
import com.deepcommerce.proto.configuration.GetFeatureFlagRequest;
import com.deepcommerce.proto.configuration.ListConfigEntriesRequest;
import com.deepcommerce.proto.configuration.ListConfigEntriesResponse;
import com.deepcommerce.proto.configuration.ListFeatureFlagsRequest;
import com.deepcommerce.proto.configuration.ListFeatureFlagsResponse;
import io.grpc.stub.StreamObserver;
import org.springframework.data.domain.PageRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@DirtiesContext
class UconfigurationApplicationTests extends AbstractIntegrationTest {
    @Autowired ConfigurationService service;
    @Autowired ConfigurationController controller;
    @Autowired ConfigEntryAdminGrpcService configGrpc;
    @Autowired FeatureFlagAdminGrpcService flagGrpc;
    @Autowired CanaryEvaluator canary;
    @Autowired ConfigurationMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("6");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void rejectsUnreconciledConfigurationsBeforeDdl() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("1").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.update("INSERT INTO configurations(id, status) VALUES (27, 'INACTIVE')");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var definition = jdbc.queryForMap("SHOW CREATE TABLE configurations");

            var failure = assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade));
            assertThat(failure).hasMessageContaining("reconciliation");
            assertThat(jdbc.queryForMap("SHOW CREATE TABLE configurations")).isEqualTo(definition);
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            assertThat(jdbc.queryForObject("SELECT status FROM configurations WHERE id=27", String.class)).isEqualTo("INACTIVE");
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'outbox_events'")).isEmpty();
        }
    }

    @Test
    void preservesExistingApprovalHistoryOnUpgrade() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("4").load().migrate();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.update("""
                    INSERT INTO approval_chains(chain_code,chain_name,config_yaml,enabled)
                    VALUES ('TEST','Existing','steps: []',false)
                    """);
            jdbc.update("""
                    INSERT INTO config_history(config_key,config_value,previous_value,changed_by,change_type)
                    VALUES ('test-key','after','before','test','UPDATE')
                    """);
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            guard.migrate(upgrade);
            guard.migrate(upgrade);
            assertThat(jdbc.queryForObject("SELECT chain_name FROM approval_chains WHERE version=0 AND enabled=false",
                    String.class)).isEqualTo("Existing");
            assertThat(jdbc.queryForObject("SELECT previous_value FROM config_history WHERE version=0 AND config_value='after'",
                    String.class)).isEqualTo("before");
        }
    }

    @Test
    void rejectsStaleConfigAndExposesTheCommittedVersion() {
        var entry = new ConfigEntry();
        entry.setConfigKey("test-key");
        entry.setConfigValue("first");
        entry.setScope("test");
        var id = controller.saveConfig(entry).getData().getId();
        var stale = service.findConfigById(id);
        var current = controller.getConfig(id).getData();
        current.setConfigValue("second");
        var saved = service.saveConfig(current);
        assertThat(saved.getVersion()).isEqualTo(stale.getVersion() + 1);
        stale.setConfigValue("stale");
        assertThat(assertThrows(ObjectOptimisticLockingFailureException.class, () -> service.saveConfig(stale)))
                .isNotNull();
        assertThat(controller.listConfigs(PageRequest.of(0, 10)).getData().getData())
                .extracting(ConfigEntry::getConfigValue).containsExactly("second");
        com.deepcommerce.proto.configuration.ConfigEntry read = unary(observer ->
                configGrpc.getConfigEntry(GetConfigEntryRequest.newBuilder().setId(id).build(), observer));
        assertThat(read.getVersion()).isEqualTo(saved.getVersion().intValue());
        assertThat(read.getConfigValue()).isEqualTo("second");
        ListConfigEntriesResponse page = unary(observer ->
                configGrpc.listConfigEntries(ListConfigEntriesRequest.getDefaultInstance(), observer));
        assertThat(page.getEntriesList()).containsExactly(read);
    }

    @Test
    void disabledFlagCannotBeEnabledByAllowList() {
        var flag = new FeatureFlag();
        flag.setFlagKey("test-flag");
        flag.setWhiteList("test-user");
        flag.setGrayScalePercent(0);
        var id = controller.saveFlag(flag).getData().getId();
        assertThat(canary.isEnabled("test-flag", "test-user")).isFalse();
        assertThat(canary.isEnabled("unknown")).isFalse();
        var current = controller.getFlag(id).getData();
        current.setEnabled(true);
        service.saveFlag(current);
        assertThat(canary.isEnabled("test-flag", "test-user")).isTrue();
        assertThat(canary.isEnabled("test-flag", "other")).isFalse();
        assertThat(controller.listFlags(PageRequest.of(0, 10)).getData().getTotal()).isOne();
        com.deepcommerce.proto.configuration.FeatureFlag read = unary(observer ->
                flagGrpc.getFeatureFlag(GetFeatureFlagRequest.newBuilder().setId(id).build(), observer));
        assertThat(read.getEnabled()).isTrue();
        ListFeatureFlagsResponse page = unary(observer ->
                flagGrpc.listFeatureFlags(ListFeatureFlagsRequest.getDefaultInstance(), observer));
        assertThat(page.getFlagsList()).containsExactly(read);
    }

    @Test
    void readsRuleAndRejectsUnknownIdentifiers() {
        var rule = new ComplianceRule();
        rule.setName("test-rule");
        rule.setActive(false);
        var id = controller.saveRule(rule).getData().getId();
        assertThat(controller.getRule(id).getData().getName()).isEqualTo("test-rule");
        assertThat(controller.listRules(PageRequest.of(0, 10)).getData().getTotal()).isOne();
        assertThat(assertThrows(DcException.class, () -> service.findConfigById(-1L)).getErrorCode())
                .isEqualTo(DcErrorCode.NOT_FOUND);
        assertThat(assertThrows(DcException.class, () -> service.findRuleById(-1L)).getErrorCode())
                .isEqualTo(DcErrorCode.NOT_FOUND);
        assertThat(assertThrows(DcException.class, () -> service.findFlagById(-1L)).getErrorCode())
                .isEqualTo(DcErrorCode.NOT_FOUND);
    }

    private static <T> T unary(Consumer<StreamObserver<T>> call) {
        var replies = new java.util.ArrayList<T>();
        var completed = new java.util.concurrent.atomic.AtomicBoolean();
        call.accept(new StreamObserver<>() {
            public void onNext(T reply) { replies.add(reply); }
            public void onError(Throwable error) { throw new AssertionError(error); }
            public void onCompleted() { completed.set(true); }
        });
        assertThat(completed).isTrue();
        assertThat(replies).hasSize(1);
        return replies.get(0);
    }
}
