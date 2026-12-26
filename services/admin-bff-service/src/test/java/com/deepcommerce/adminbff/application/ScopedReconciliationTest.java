package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.adapter.web.ReconciliationController;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ScopedReconciliationTest {
    private static final String PATH = "/admin/api/v1/reconciliation-records";
    private static final String INSERT = """
            INSERT INTO management_recon_rows VALUES ('T',?,'FR','Seller','WEB',?,?,?,?,'ORDER','EUR',
                123456789012345.1234,123456789012345.1233,0.0001,?,?,1700000000000)
            """;
    private JdbcTemplate db;
    private NamedParameterJdbcTemplate named;
    private MockMvc mvc;
    private ScopedReconciliation reader;

    private MockMvc http(ScopedReconciliation service) {
        return MockMvcBuilders.standaloneSetup(new ReconciliationController(Optional.ofNullable(service))).build();
    }

    private void login(String maison) {
        UserContext.set(UserContext.builder().userId("Finance").roles(Set.of("fin")).channelScope(Set.of("WEB"))
                .activeTransactionScope(TransactionScope.builder().tenantId("T").maisonId(maison)
                        .marketId("FR").sellingEntityId("Seller").build()).build());
    }

    @BeforeEach void setup() {
        named = ScopedCallMetricsTest.database();
        db = named.getJdbcTemplate();
        new ResourceDatabasePopulator(new ClassPathResource("management_reconciliation.sql")).execute(db.getDataSource());
        reader = new ScopedReconciliation(named);
        mvc = http(reader);
        login("A");
        for (String maison : List.of("A","a")) {
            db.update("INSERT INTO management_recon_grants VALUES ('T',?,'FR','Seller','WEB','vendor','Finance')", maison);
            db.update("INSERT INTO management_recon_heads VALUES ('T',?,'FR','Seller','WEB','vendor',2,'2037-01-01')", maison);
        }
    }

    @AfterEach void clear() { UserContext.clear(); }

    @Test void exactCountIncludesTheOnlyDiscrepancyOnTheLastPage() {
        var rows = new ArrayList<Object[]>();
        for (int i = 1; i <= 1001; i++) {
            rows.add(new Object[]{"A", "vendor", 2, i, "R" + i, i == 1 ? "DISCREPANCY" : "MATCHED", i == 1 ? "DISCREPANCY" : "MATCHED"});
        }
        db.batchUpdate(INSERT, rows);
        db.update(INSERT, "a", "vendor", 2, 1002, "R1", "DISCREPANCY", "DISCREPANCY");
        db.update(INSERT, "A", "vendor", 1, 1003, "R1", "DISCREPANCY", "DISCREPANCY");
        db.update(INSERT, "A", "Vendor", 2, 1004, "R1", "DISCREPANCY", "DISCREPANCY");
        var runner = new ApplicationContextRunner()
                .withUserConfiguration(ScopedReconciliation.class, ScopedCallMetricsTest.Transactions.class)
                .withBean(NamedParameterJdbcTemplate.class, () -> named)
                .withBean(DataSourceTransactionManager.class, () -> new DataSourceTransactionManager(db.getDataSource()));
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(ScopedReconciliation.class));
        runner.withPropertyValues("ce.management.reconciliation.enabled=true").run(ctx -> {
            var store = ctx.getBean(ScopedReconciliation.class);
            assertThat(org.springframework.aop.support.AopUtils.isAopProxy(store)).isTrue();
            var kpi = new HashMap<String, Object>();
            ScopedReconciliation.addKpi(kpi, Optional.of(store));
            assertThat(kpi).containsEntry("discrepancyRecords", 1L).containsEntry("discrepancyRecordsStatus", "AVAILABLE");
            var api = http(store);
            api.perform(get(PATH).param("page","10").param("size","100")).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control","no-store"))
                    .andExpect(jsonPath("$.data.total").value(1001)).andExpect(jsonPath("$.data.hasNext").value(false))
                    .andExpect(jsonPath("$.data.data.length()").value(1)).andExpect(jsonPath("$.data.data[0].id").value(1))
                    .andExpect(jsonPath("$.data.data[0].platformAmount").value("123456789012345.1234"))
                    .andExpect(jsonPath("$.data.data[0].diffAmount").value("0.0001"))
                    .andExpect(jsonPath("$.data.data[0].allowedActions").isEmpty());
            api.perform(get("/admin/api/v1/av/reconciliation").param("page","10").param("size","100"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1001))
                    .andExpect(jsonPath("$.data.data[0].status").value("mismatch"))
                    .andExpect(jsonPath("$.data.data[0].id").value("R1"))
                    .andExpect(jsonPath("$.data.data[0].lastRun").value("2023-11-14T22:13:20Z"));
            assertThat(store.list("DISCREPANCY",0,10).getTotal()).isEqualTo(store.discrepancies());
            login("a");
            assertThat(store.list(null,0,10).getData()).extracting(ScopedReconciliation.Row::id).containsExactly(1002L);
        });
    }

    @Test void readyEmptyAndNoMatchDoNotInventRecords() throws Exception {
        assertThat(reader.discrepancies()).isZero();
        mvc.perform(get(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.data.data").isEmpty());
        db.update(INSERT, "A","vendor",2,1,"R1","MATCHED","MATCHED");
        mvc.perform(get(PATH).param("status","CLOSED")).andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.data").isEmpty());
        db.update("UPDATE management_recon_rows SET state_code='CLOSED'");
        mvc.perform(get("/admin/api/v1/av/reconciliation")).andExpect(jsonPath("$.data.data[0].status").value("matched"))
                .andExpect(jsonPath("$.data.data[0].recordStatus").value("CLOSED"));
        mvc.perform(get(PATH).param("size","101")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).param("status","unexpected")).andExpect(status().isBadRequest());
    }

    @Test void unavailableOrPartialSourceNeverBecomesAZeroKpi() throws Exception {
        db.update("INSERT INTO management_recon_grants VALUES ('T','A','FR','Seller','WEB','other','Finance')");
        mvc.perform(get(PATH)).andExpect(status().isServiceUnavailable());
        db.update("INSERT INTO management_recon_heads VALUES ('T','A','FR','Seller','WEB','other',3,'2020-01-01')");
        mvc.perform(get(PATH)).andExpect(status().isServiceUnavailable());
        var slow = mock(ScopedReconciliation.class);
        when(slow.discrepancies()).thenThrow(new QueryTimeoutException("private detail"));
        when(slow.list(null,0,10)).thenThrow(new QueryTimeoutException("private detail"));
        for (var source : List.of(Optional.of(reader), Optional.of(slow), Optional.<ScopedReconciliation>empty())) {
            Map<String,Object> kpi = new HashMap<>();
            kpi.put("discrepancyRecords", 99L);
            kpi.put("other", 7L);
            ScopedReconciliation.addKpi(kpi, source);
            assertThat(kpi).doesNotContainKey("discrepancyRecords").containsEntry("other", 7L)
                    .containsEntry("discrepancyRecordsStatus", "UNAVAILABLE");
            http(source.orElse(null)).perform(get(PATH)).andExpect(status().isServiceUnavailable())
                    .andExpect(content().string(""));
        }
    }

    @Test void requiresRoleChannelScopeAndCurrentSubjectGrant() throws Exception {
        UserContext.get().setRoles(Set.of("ops"));
        mvc.perform(get(PATH)).andExpect(status().isForbidden());
        login("A");
        UserContext.get().setChannelScope(Set.of("web"));
        mvc.perform(get(PATH)).andExpect(status().isForbidden());
        login("A");
        UserContext.get().setUserId("finance");
        mvc.perform(get(PATH)).andExpect(status().isForbidden());
        login("A");
        db.update("DELETE FROM management_recon_grants");
        assertThatThrownBy(() -> ScopedReconciliation.addKpi(new HashMap<>(), Optional.of(reader)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("403");
        mvc.perform(get(PATH)).andExpect(status().isForbidden());
        UserContext.clear();
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    @Test void legacyNumericActionsCannotWriteEvenWhenAnIdExists() throws Exception {
        db.update(INSERT,"A","vendor",2,1,"R1","DISCREPANCY","DISCREPANCY");
        for (String action : List.of("confirm","adjust","close")) {
            mvc.perform(post(PATH + "/1/" + action)).andExpect(status().isServiceUnavailable());
        }
        assertThat(reader.discrepancies()).isOne();
    }
}
