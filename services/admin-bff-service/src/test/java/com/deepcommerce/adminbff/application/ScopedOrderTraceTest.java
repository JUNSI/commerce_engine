package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.adapter.web.OrderTraceController;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(OutputCaptureExtension.class)
class ScopedOrderTraceTest {
    static final String PATH = "/admin/api/v1/av/traces";
    static final String HEADER = "X-CE-Order-Reference";
    static final String REF = "ABC0123456789ABC";
    static final String VERSION = "a".repeat(64);
    JdbcTemplate db;
    MockMvc mvc;

    private MockMvc routes(ScopedOrderTrace reader) {
        return MockMvcBuilders.standaloneSetup(new OrderTraceController(Optional.ofNullable(reader))).build();
    }

    @BeforeEach void setup() {
        var named = ScopedCallMetricsTest.database();
        db = named.getJdbcTemplate();
        new ResourceDatabasePopulator(new ClassPathResource("management_order_trace.sql")).execute(db.getDataSource());
        mvc = routes(new ScopedOrderTrace(named));
        UserContext.set(UserContext.builder().userId("Auditor").roles(Set.of("auditor"))
                .channelScope(Set.of("WEB")).activeTransactionScope(TransactionScope.builder()
                        .tenantId("T").maisonId("A").marketId("FR").sellingEntityId("Seller").build()).build());
        grant("A", "WEB", REF);
    }

    @AfterEach void clear() { UserContext.clear(); }

    void grant(String maison, String channel, String ref) {
        db.update("INSERT INTO management_order_trace_grants VALUES (?,?,?,?,?,?,?)",
                "Auditor".getBytes(UTF_8), "T".getBytes(UTF_8), maison.getBytes(UTF_8), "FR".getBytes(UTF_8),
                "Seller".getBytes(UTF_8), channel.getBytes(UTF_8), ref.getBytes(UTF_8));
    }

    UUID fact(String maison, String channel, String ref, int sequence) {
        var id = UUID.randomUUID();
        db.update("INSERT INTO management_order_trace VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                "T".getBytes(UTF_8), maison.getBytes(UTF_8), "FR".getBytes(UTF_8), "Seller".getBytes(UTF_8),
                channel.getBytes(UTF_8), ref.getBytes(UTF_8), sequence, id.toString(), UUID.randomUUID().toString(),
                VERSION, UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "PENDING", "TIMEOUT", "UNKNOWN", "PENDING");
        return id;
    }

    @Test void exactScopeAndOriginalReferencePrecedeSinglePaginationAcrossAttempts() throws Exception {
        for (String other : List.of("a", "B")) {
            grant(other, "WEB", REF);
            fact(other, "WEB", REF, 1);
        }
        grant("A", "APP", REF);
        fact("A", "APP", REF, 1);
        fact("A", "WEB", "OTHER", 1);
        fact("A", "WEB", REF.toLowerCase(Locale.ROOT), 1);
        var second = fact("A", "WEB", REF, 2);
        var first = fact("A", "WEB", REF, 1);
        for (int page : List.of(0, 1, 0)) {
            var result = mvc.perform(get(PATH).header(HEADER, REF).param("page", "" + page).param("size", "1"))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.data.total").value(2)).andExpect(jsonPath("$.data.hasNext").value(page == 0))
                    .andExpect(jsonPath("$.data.data.length()").value(1))
                    .andExpect(jsonPath("$.data.data[0].attemptId").value((page == 0 ? first : second).toString()))
                    .andExpect(jsonPath("$.data.data[0].releaseId").value(VERSION))
                    .andExpect(jsonPath("$.data.data[0].externalResult").value("UNKNOWN"))
                    .andExpect(jsonPath("$.data.data[0].reason").value("TIMEOUT")).andReturn();
            assertThat(result.getResponse().getContentAsString()).doesNotContain(REF, "Auditor", "Seller");
        }
        mvc.perform(get(PATH).header(HEADER, "OTHER")).andExpect(status().isNotFound());
        UserContext.get().setChannelScope(Set.of("WEB", "APP"));
        mvc.perform(get(PATH).header(HEADER, REF)).andExpect(status().isNotFound());
    }

    @Test void everyReadRechecksCurrentGrantAndPrincipal() throws Exception {
        mvc.perform(get(PATH).header(HEADER, REF)).andExpect(status().isNotFound());
        fact("A", "WEB", REF, 1);
        mvc.perform(get(PATH).header(HEADER, REF)).andExpect(status().isOk());
        UserContext.get().setUserId("auditor");
        mvc.perform(get(PATH).header(HEADER, REF)).andExpect(status().isNotFound());
        UserContext.get().setUserId("Auditor");
        db.update("DELETE FROM management_order_trace_grants");
        mvc.perform(get(PATH).header(HEADER, REF)).andExpect(status().isNotFound());
    }

    @Test void requiresBothPermissionsWorkspaceChannelAndIdentity() throws Exception {
        fact("A", "WEB", REF, 1);
        for (String role : List.of("ops", "security")) {
            UserContext.get().setRoles(Set.of(role));
            mvc.perform(get(PATH).header(HEADER, REF)).andExpect(status().isForbidden());
        }
        UserContext.get().setRoles(Set.of("auditor"));
        UserContext.get().setChannelScope(Set.of("*"));
        mvc.perform(get(PATH).header(HEADER, REF)).andExpect(status().isForbidden());
        UserContext.get().setChannelScope(Set.of("WEB"));
        UserContext.get().setActiveTransactionScope(null);
        mvc.perform(get(PATH).header(HEADER, REF)).andExpect(status().isForbidden());
        UserContext.clear();
        mvc.perform(get(PATH).header(HEADER, REF)).andExpect(status().isUnauthorized());
    }

    @Test void defaultOffAndTransactionalReaderRechecksAllWorkspaceDimensions() {
        fact("A", "WEB", REF, 1);
        var runner = new ApplicationContextRunner()
                .withUserConfiguration(ScopedOrderTrace.class, ScopedCallMetricsTest.Transactions.class)
                .withBean(NamedParameterJdbcTemplate.class, () -> new NamedParameterJdbcTemplate(db))
                .withBean(DataSourceTransactionManager.class, () -> new DataSourceTransactionManager(db.getDataSource()));
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(ScopedOrderTrace.class));
        runner.withPropertyValues("ce.management.order-trace.enabled=true").run(ctx -> {
            var service = ctx.getBean(ScopedOrderTrace.class);
            assertThat(org.springframework.aop.support.AopUtils.isAopProxy(service)).isTrue();
            var http = routes(service);
            http.perform(get(PATH).header(HEADER, REF)).andExpect(status().isOk());
            var caller = UserContext.get();
            var original = caller.getActiveTransactionScope();
            for (var scope : List.of(
                    TransactionScope.builder().tenantId("t").maisonId("A").marketId("FR").sellingEntityId("Seller").build(),
                    TransactionScope.builder().tenantId("T").maisonId("B").marketId("FR").sellingEntityId("Seller").build(),
                    TransactionScope.builder().tenantId("T").maisonId("A").marketId("fr").sellingEntityId("Seller").build(),
                    TransactionScope.builder().tenantId("T").maisonId("A").marketId("FR").sellingEntityId("seller").build())) {
                caller.setActiveTransactionScope(scope);
                http.perform(get(PATH).header(HEADER, REF)).andExpect(status().isNotFound());
            }
            caller.setActiveTransactionScope(original);
            db.update("DELETE FROM management_order_trace_grants");
            http.perform(get(PATH).header(HEADER, REF)).andExpect(status().isNotFound());
            db.execute("DROP TABLE management_order_trace_grants");
            http.perform(get(PATH).header(HEADER, REF)).andExpect(status().isServiceUnavailable());
        });
    }

    @Test void noGlobalFallbackOrAmbiguousInput() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).header(HEADER, REF, "OTHER")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).header(HEADER, REF + ",OTHER")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).header(HEADER, REF).param("size", "101")).andExpect(status().isBadRequest());
        routes(null).perform(get(PATH).header(HEADER, REF)).andExpect(status().isServiceUnavailable());
    }

    @Test void unavailableAndMalformedEvidenceNeverReturnAnEmptySuccessOrRawDiagnostic(CapturedOutput output)
            throws Exception {
        var slow = mock(ScopedOrderTrace.class);
        when(slow.read(REF, 0, 20)).thenThrow(new QueryTimeoutException("private-provider-detail"));
        routes(slow).perform(get(PATH).header(HEADER, REF)).andExpect(status().isServiceUnavailable())
                .andExpect(content().string(""));
        fact("A", "WEB", REF, 1);
        db.update("UPDATE management_order_trace SET reason_code=?", "private-provider-detail");
        mvc.perform(get(PATH).header(HEADER, REF)).andExpect(status().isServiceUnavailable())
                .andExpect(content().string(""));
        assertThat(output.getAll()).doesNotContain("private-provider-detail");
    }
}
