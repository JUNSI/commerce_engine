package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.adapter.web.CrmProxyController;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.assertj.core.api.ThrowableAssert;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ScopedCrmSegmentsTest {
    private static final String ROOT = "/admin/api/v1/crm/Cafe/segments";
    private static final String JSON = "{\"segmentId\":\"vip\",\"name\":\"Gold\"}";
    private static final Map<String, Object> GOLD = Map.of("segmentId", "vip", "name", "Gold");
    private NamedParameterJdbcTemplate db;
    private ApplicationContextRunner runner;

    @BeforeEach void setup() {
        db = ScopedCallMetricsTest.database();
        var source = db.getJdbcTemplate().getDataSource();
        var schema = new ResourceDatabasePopulator(new ClassPathResource("management_crm_segments.sql"));
        schema.execute(source);
        schema.execute(source);
        runner = new ApplicationContextRunner()
                .withUserConfiguration(ScopedCrmSegments.class, ScopedCallMetricsTest.Transactions.class)
                .withBean(NamedParameterJdbcTemplate.class, () -> db)
                .withBean(DataSourceTransactionManager.class, () -> new DataSourceTransactionManager(source));
        login("Tenant", "A", "WEB");
    }

    private static void login(String tenant, String maison, String... channels) {
        UserContext.set(UserContext.builder().userId("operator").roles(Set.of("sys_admin"))
                .activeTransactionScope(TransactionScope.builder().tenantId(tenant).maisonId(maison)
                        .marketId("CN").sellingEntityId("seller").build())
                .channelScope(Set.of(channels)).build());
    }

    private void grant(String tenant, String maison, String channel, boolean edit) {
        db.getJdbcTemplate().update("""
                INSERT INTO management_crm_segment_grants
                (subject_id, tenant_id, maison_id, market_id, seller_id, vendor, channel, can_edit)
                VALUES ('operator', ?, ?, 'CN', 'seller', 'Cafe', ?, ?)
                """, tenant, maison, channel, edit);
    }

    private static MockMvc mvc(Optional<ScopedCrmSegments> service) {
        return MockMvcBuilders.standaloneSetup(new CrmProxyController(null, service, null, null)).build();
    }

    private ApplicationContextRunner enabled() {
        return runner.withPropertyValues("ce.management.crm-segments.enabled=true");
    }

    @AfterEach void clear() { UserContext.clear(); }

    @Test void disabledHasNoLegacyFallback() throws Exception {
        runner.run(context -> assertThat(context).doesNotHaveBean(ScopedCrmSegments.class));
        var mvc = mvc(Optional.empty());
        mvc.perform(get(ROOT)).andExpect(status().isServiceUnavailable());
        mvc.perform(post(ROOT).contentType("application/json").content(JSON)).andExpect(status().isServiceUnavailable());
        mvc.perform(put(ROOT + "/1?revision=1").contentType("application/json").content(JSON))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(delete(ROOT + "/1?revision=1")).andExpect(status().isServiceUnavailable());
    }

    @Test void sameSegmentKeyIsIsolatedBeforeCountPagingAndMutation() {
        enabled().run(context -> {
            var service = context.getBean(ScopedCrmSegments.class);
            grant("Tenant", "A", "WEB", true);
            var id = (Long) service.create("Cafe", GOLD).get("id");
            service.create("Cafe", Map.of("segmentId", "VIP", "name", "Silver"));
            for (var other : List.of(List.of("tenant", "A", "WEB"), List.of("Tenant", "B", "WEB"),
                    List.of("Tenant", "A", "APP"))) {
                grant(other.get(0), other.get(1), other.get(2), true);
                login(other.get(0), other.get(1), other.get(2));
                assertThat(service.list("Cafe", 0, 1).getTotal()).isZero();
                service.create("Cafe", GOLD);
                assertThat(service.list("Cafe", 0, 1).getTotal()).isOne();
                failure(404, () -> service.replace("Cafe", id, 1, GOLD));
                failure(404, () -> service.delete("Cafe", id, 1));
            }
            login("Tenant", "A", "WEB");
            var page = service.list("Cafe", 0, 1);
            assertThat(page.getTotal()).isEqualTo(2);
            assertThat(page.getHasNext()).isTrue();
            assertThat(page.getData().get(0)).containsEntry("id", id).containsEntry("revision", 1L);
            assertThat(service.list("Cafe", 1, 1).getHasNext()).isFalse();
            failure(409, () -> service.create("Cafe", GOLD));
        });
    }

    @Test void exactSubjectChannelAndVendorGrantsAreRequiredEvenForAdmin() {
        enabled().run(context -> {
            var s = context.getBean(ScopedCrmSegments.class);
            grant("Tenant", "A", "WEB", false);
            grant("Tenant", "A", "APP", true);
            assertThat(s.list("Cafe", 0, 1).getTotal()).isZero();
            failure(403, () -> s.create("Cafe", GOLD));
            failure(403, () -> s.list("Café", 0, 1));
            failure(403, () -> s.list("cafe", 0, 1));
            UserContext.get().setUserId("Operator");
            failure(403, () -> s.list("Cafe", 0, 1));
            login("Tenant", "A", "WEB", "APP");
            failure(403, () -> s.list("Cafe", 0, 1));
            failure(403, () -> s.create("Cafe", GOLD));
            login("Tenant", "A", "APP");
            var id = (Long) s.create("Cafe", GOLD).get("id");
            db.getJdbcTemplate().update("DELETE FROM management_crm_segment_grants");
            failure(403, () -> s.delete("Cafe", id, 1));
            UserContext.get().setActiveTransactionScope(null);
            failure(403, () -> s.list("Cafe", 0, 1));
            UserContext.clear();
            failure(401, () -> s.list("Cafe", 0, 1));
        });
    }

    @Test void httpContractRejectsInjectedOwnershipAndStaleWrites() {
        enabled().run(context -> {
            var mvc = mvc(Optional.of(context.getBean(ScopedCrmSegments.class)));
            grant("Tenant", "A", "WEB", true);
            mvc.perform(get(ROOT + "?size=101")).andExpect(status().isBadRequest());
            for (String key : List.of("tenant", "vendor", "memberCount", "channel", "revision", "id")) {
                mvc.perform(post(ROOT).contentType("application/json")
                        .content(JSON.replace("}", ",\"" + key + "\":1}"))).andExpect(status().isBadRequest());
            }
            mvc.perform(post(ROOT).contentType("application/json").content(JSON)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.id").value(1)).andExpect(jsonPath("$.data.revision").value(1));
            mvc.perform(put(ROOT + "/1").contentType("application/json").content(JSON))
                    .andExpect(status().isBadRequest());
            mvc.perform(put(ROOT + "/1?revision=1").contentType("application/json").content(JSON))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.revision").value(2));
            mvc.perform(delete(ROOT + "/1?revision=1")).andExpect(status().isConflict());
            mvc.perform(delete(ROOT + "/1?revision=2")).andExpect(status().isOk());
            mvc.perform(get(ROOT)).andExpect(jsonPath("$.data.total").value(0));
        });
    }

    @Test void concurrentEditsCannotBothCommitAgainstOneRevision() {
        enabled().run(context -> {
            var service = context.getBean(ScopedCrmSegments.class);
            grant("Tenant", "A", "WEB", true);
            var id = (Long) service.create("Cafe", GOLD).get("id");
            var pool = Executors.newFixedThreadPool(2);
            var barrier = new CyclicBarrier(2);
            Callable<Integer> update = () -> {
                login("Tenant", "A", "WEB");
                try {
                    barrier.await(5, TimeUnit.SECONDS);
                    service.replace("Cafe", id, 1, GOLD);
                    return 200;
                } catch (ResponseStatusException e) {
                    return e.getStatusCode().value();
                } finally {
                    UserContext.clear();
                }
            };
            try {
                var left = pool.submit(update);
                var right = pool.submit(update);
                assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                        .containsExactlyInAnyOrder(200, 409);
                assertThat(service.list("Cafe", 0, 1).getData().get(0)).containsEntry("revision", 2L);
            } finally {
                pool.shutdownNow();
            }
        });
    }

    private static void failure(int status, ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(status));
    }
}
