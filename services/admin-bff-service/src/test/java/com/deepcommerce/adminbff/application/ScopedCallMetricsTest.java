package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.adapter.web.AdapterProxyController;
import com.deepcommerce.adminbff.application.AdapterDiagnostics.Family;
import com.deepcommerce.adminbff.application.AdapterDiagnostics.Grant;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ScopedCallMetricsTest {
    private static final String ROOT = "/admin/api/v1/";
    private static final String LOGS = ROOT + "call-logs";
    private static final String WINDOWS = ROOT + "adapters/Cafe/metrics";
    private static final String SUMMARY = ROOT + "adapters/aggregate/metrics";
    private ScopedCallMetrics metrics;
    private NamedParameterJdbcTemplate db;
    private MockMvc mvc;

    @BeforeEach void setup() {
        db = database();
        metrics = new ScopedCallMetrics(db);
        mvc = routes(Optional.of(metrics));
        login("Tenant", "A");
    }

    static NamedParameterJdbcTemplate database() {
        String name = "ce_it_" + UUID.randomUUID().toString().replace("-", "");
        String port = System.getenv("CE_TEST_MYSQL_PORT");
        var source = port == null
                ? new DriverManagerDataSource("jdbc:h2:mem:" + name + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "")
                : new DriverManagerDataSource("jdbc:mysql://127.0.0.1:" + Integer.parseInt(port) + "/" + name
                        + "?createDatabaseIfNotExist=true&sslMode=REQUIRED",
                        System.getenv("CE_TEST_MYSQL_USER"), System.getenv("CE_TEST_MYSQL_PASSWORD"));
        var schema = new ResourceDatabasePopulator(new ClassPathResource("management_call_metrics.sql"));
        schema.execute(source);
        schema.execute(source);
        return new NamedParameterJdbcTemplate(source);
    }

    private MockMvc routes(Optional<ScopedCallMetrics> store) {
        return MockMvcBuilders.standaloneSetup(new AdapterProxyController(null, null, null, store,
                null, null, null, null, null, null, null, null, null, null)).build();
    }

    private void login(String tenant, String maison) {
        UserContext.set(UserContext.builder().userId("operator").roles(Set.of("sys_admin"))
                .channelScope(Set.of("WEB", "APP")).activeTransactionScope(TransactionScope.builder()
                        .tenantId(tenant).maisonId(maison).marketId("CN").sellingEntityId("Seller").build()).build());
    }

    private Grant grant(String tenant, String maison, String channel, String vendor) {
        return new Grant("operator", tenant, maison, "CN", "Seller", channel, Family.CRM, vendor, "plan");
    }

    @AfterEach void clear() { UserContext.clear(); }

    @Test void scopePrecedesCountPaginationAndHourlyStatistics() throws Exception {
        metrics.record(grant("Tenant", "A", "WEB", "Cafe"), UUID.randomUUID(), 200, 11);
        metrics.record(grant("Tenant", "A", "APP", "Cafe"), UUID.randomUUID(), 500, 29);
        metrics.record(grant("Tenant", "A", "WEB", "Café"), UUID.randomUUID(), 200, 3);
        metrics.record(grant("Tenant", "A", "WEB", "cafe"), UUID.randomUUID(), 200, 2);
        metrics.record(grant("tenant", "A", "WEB", "Cafe"), UUID.randomUUID(), 500, 800);
        metrics.record(grant("Ténant", "A", "WEB", "Cafe"), UUID.randomUUID(), 500, 900);
        metrics.record(grant("Tenant", "A", "web", "Cafe"), UUID.randomUUID(), 500, 750);
        for (var other : List.of(
                new Grant("operator", "Tenant", "A", "HK", "Seller", "WEB", Family.CRM, "Cafe", "plan"),
                new Grant("operator", "Tenant", "A", "CN", "seller", "WEB", Family.CRM, "Cafe", "plan"))) {
            metrics.record(other, UUID.randomUUID(), 500, 850);
        }
        for (int i = 0; i < 51; i++) {
            metrics.record(grant("Tenant", "B", "WEB", "Cafe"), UUID.randomUUID(), 500, 999);
        }
        db.getJdbcTemplate().update("UPDATE management_call_metrics SET hour_utc=100, observed_ms=360000000");
        mvc.perform(get(LOGS + "/Cafe?page=0&size=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2)).andExpect(jsonPath("$.data.hasNext").value(true))
                .andExpect(jsonPath("$.data.data[0].durationMs").value(29))
                .andExpect(jsonPath("$.data.data[0].attemptId").doesNotExist());
        mvc.perform(get(LOGS + "/Cafe?page=1&size=1")).andExpect(jsonPath("$.data.hasNext").value(false))
                .andExpect(jsonPath("$.data.data[0].durationMs").value(11));
        mvc.perform(get(WINDOWS)).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.data[0].successCalls").value(1))
                .andExpect(jsonPath("$.data.data[0].failureCalls").value(1))
                .andExpect(jsonPath("$.data.data[0].p99LatencyMs").value(29))
                .andExpect(jsonPath("$.data.data[0].qps").value(2.0 / 3600))
                .andExpect(jsonPath("$.data.data[0].avgLatencyMs").value(20.0));
        mvc.perform(get(SUMMARY)).andExpect(jsonPath("$.data.totalAdapters").value(3))
                .andExpect(jsonPath("$.data.totalCalls").value(4)).andExpect(jsonPath("$.data.failCalls").value(1));
        login("Tenant", "B");
        mvc.perform(get(LOGS)).andExpect(jsonPath("$.data.total").value(51));
        UserContext.clear();
        mvc.perform(get(LOGS).header("X-Tenant", "Tenant")).andExpect(status().isUnauthorized());
        login("Tenant", "A");
        mvc.perform(get(LOGS)).andExpect(jsonPath("$.data.total").value(4));
    }

    @Test void disabledMissingAndAmbiguousScopesNeverUseLegacyStorage() throws Exception {
        routes(Optional.empty()).perform(get(LOGS)).andExpect(status().isServiceUnavailable());
        mvc.perform(get(LOGS + "?page=-1")).andExpect(status().isBadRequest());
        mvc.perform(get(LOGS + "?size=101")).andExpect(status().isBadRequest());
        UserContext.get().setRoles(Set.of("ops"));
        mvc.perform(get(LOGS)).andExpect(status().isForbidden());
        login("Tenant", "A");
        UserContext.get().setChannelScope(Set.of("WEB", "*"));
        mvc.perform(get(SUMMARY)).andExpect(status().isForbidden());
        login("Tenant", "A");
        UserContext.get().setActiveTransactionScope(null);
        mvc.perform(get(WINDOWS)).andExpect(status().isForbidden());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class Transactions {}

    @Test void disabledByDefaultAndEnabledReadsUseTheTransactionalBean() {
        var runner = new ApplicationContextRunner()
                .withUserConfiguration(ScopedCallMetrics.class, Transactions.class)
                .withBean(NamedParameterJdbcTemplate.class, () -> db)
                .withBean(DataSourceTransactionManager.class,
                        () -> new DataSourceTransactionManager(db.getJdbcTemplate().getDataSource()));
        runner.run(context -> assertThat(context).doesNotHaveBean(ScopedCallMetrics.class));
        runner.withPropertyValues("ce.management.call-metrics.enabled=true").run(context -> {
            var store = context.getBean(ScopedCallMetrics.class);
            assertThat(org.springframework.aop.support.AopUtils.isAopProxy(store)).isTrue();
            store.record(grant("Tenant", "A", "WEB", "Cafe"), UUID.randomUUID(), 204, 15);
            assertThat(store.logs("Cafe", 0, 10).getTotal()).isOne();
            login("Tenant", "B");
            assertThat(store.logs("Cafe", 0, 10).getTotal()).isZero();
        });
    }

    @Test void duplicateAttemptCannotInflateTotals() {
        var grant = grant("Tenant", "A", "WEB", "Cafe");
        var attempt = UUID.randomUUID();
        metrics.record(grant, attempt, 204, 10);
        assertThatThrownBy(() -> metrics.record(grant, attempt, 503, 20)).isInstanceOf(DuplicateKeyException.class);
        assertThat(metrics.aggregate()).containsEntry("totalCalls", 1L).containsEntry("failCalls", 0L);
    }
}
