package com.deepcommerce.apps.management.authorization;

import com.deepcommerce.adminbff.adapter.web.AdminController;
import com.deepcommerce.adminbff.adapter.web.AvController;
import com.deepcommerce.adminbff.adapter.web.OrderTraceController;
import com.deepcommerce.adminbff.adapter.web.ReconciliationController;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ManagementEvidenceConfigurationTest {
    private static final String GRANTS = "ce.management.operator-assignments.workspaces";
    private static final String API = "ce.management.evidence-api.enabled=true";
    private static final String TRACE = "ce.management.order-trace.enabled=true";
    private static final String RECON = "ce.management.reconciliation.enabled=true";
    private static final String ROLE = "spring.profiles.active=management-api";
    private static final String WORKSPACE = "X-Workspace-Id";
    private static final String PATH = "/admin/api/v1/reconciliation-records";

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableTransactionManagement
    static class Fixture {
        @Bean @Primary VerifiedAdminIdentityClient testIdentity() { return mock(VerifiedAdminIdentityClient.class); }
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
        @Bean NamedParameterJdbcTemplate database() {
            return new NamedParameterJdbcTemplate(new DriverManagerDataSource(
                    "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));
        }
        @Bean DataSourceTransactionManager manager(NamedParameterJdbcTemplate database) {
            return new DataSourceTransactionManager(database.getJdbcTemplate().getDataSource());
        }
    }

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner().withUserConfiguration(
            Fixture.class, ManagementOperatorAssignmentsConfiguration.class, ManagementEvidenceConfiguration.class);

    private WebApplicationContextRunner enabled() {
        var result = runner.withPropertyValues(ROLE, API, TRACE, RECON, GRANTS + ".enabled=true");
        for (int i = 0; i < 2; i++) {
            String grant = GRANTS + ".grants[" + i + "].";
            String maison = i == 0 ? "A" : "B";
            result = result.withPropertyValues(grant + "subject=Alice", grant + "workspace-id=w" + maison,
                    grant + "tenant=T", grant + "maison=" + maison, grant + "market=FR", grant + "seller=Seller");
        }
        return result;
    }

    @AfterEach void clear() { UserContext.clear(); }

    @Test void requiresApiRoleWorkspaceAuthorityAndExplicitOptInPerRoute() {
        for (var options : new String[][]{{ROLE, API, TRACE, RECON}, {ROLE, GRANTS + ".enabled=true", TRACE, RECON},
                {"spring.profiles.active=management-worker", GRANTS + ".enabled=true", API, TRACE, RECON},
                {"spring.profiles.active=management-api,management-worker", GRANTS + ".enabled=true", API, TRACE, RECON},
                {ROLE, API, GRANTS + ".enabled=true"}}) {
            runner.withPropertyValues(options).run(ctx -> assertThat(ctx).hasNotFailed()
                    .doesNotHaveBean(OrderTraceController.class).doesNotHaveBean(ReconciliationController.class));
        }
        runner.withPropertyValues(ROLE, GRANTS + ".enabled=true", API, TRACE).run(ctx ->
                assertThat(ctx).hasSingleBean(OrderTraceController.class).doesNotHaveBean(ReconciliationController.class));
    }

    private static UserContext operator(String maison, String role) {
        return UserContext.builder().userId("Alice").roles(Set.of(role)).channelScope(Set.of("WEB"))
                .activeTransactionScope(TransactionScope.builder().tenantId("T").maisonId(maison)
                        .marketId("FR").sellingEntityId("Seller").build()).build();
    }

    @Test void sameThreadReauthenticatesAndFiltersSameReferenceBeforeReading() {
        enabled().run(ctx -> {
            assertThat(ctx).hasSingleBean(OrderTraceController.class).hasSingleBean(ReconciliationController.class)
                    .doesNotHaveBean(AdminController.class).doesNotHaveBean(AvController.class);
            var db = ctx.getBean(NamedParameterJdbcTemplate.class).getJdbcTemplate();
            var resources = Path.of("../../services/admin-bff-service/src/test/resources");
            new ResourceDatabasePopulator(new FileSystemResource(resources.resolve("management_reconciliation.sql")),
                    new FileSystemResource(resources.resolve("management_order_trace.sql"))).execute(db.getDataSource());
            for (String maison : new String[]{"A","B"}) {
                db.update("INSERT INTO management_recon_grants VALUES ('T',?,'FR','Seller','WEB','vendor','Alice')", maison);
                db.update("INSERT INTO management_recon_heads VALUES ('T',?,'FR','Seller','WEB','vendor',2,'2037-01-01')", maison);
                db.update("""
                        INSERT INTO management_recon_rows VALUES ('T',?,'FR','Seller','WEB','vendor',2,?,'R1',?,
                          'EUR',1,1,0,'MATCHED','MATCHED',1700000000000)
                        """, maison, maison.equals("A") ? 1 : 2, "order" + maison);
            }
            db.execute("INSERT INTO management_order_trace_grants VALUES ('Alice','T','A','FR','Seller','WEB','orderA')");
            db.execute("""
                    INSERT INTO management_order_trace VALUES ('T','A','FR','Seller','WEB','orderA',1,
                      UUID(),UUID(),REPEAT('a',64),UUID(),UUID(),'PENDING','TIMEOUT','UNKNOWN','PENDING')
                    """);
            var verifier = ctx.getBean(VerifiedAdminIdentityClient.class);
            when(verifier.authenticate("Bearer A")).thenReturn(operator("A","fin"));
            when(verifier.authenticate("Bearer B")).thenReturn(operator("B","fin"));
            when(verifier.authenticate("Bearer audit")).thenReturn(operator("A","auditor"));
            var mvc = MockMvcBuilders.webAppContextSetup(ctx).build();
            for (String maison : new String[]{"A", "B", "", "A"}) {
                UserContext.set(operator("stale","sys_admin"));
                var request = get(PATH).param("page","0").param("status","MATCHED").header(WORKSPACE, "w" + maison);
                if (maison.isEmpty()) mvc.perform(request).andExpect(status().isUnauthorized());
                else mvc.perform(request.header("Authorization","Bearer " + maison)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.total").value(1))
                        .andExpect(jsonPath("$.data.data[0].orderNo").value("order" + maison));
                assertThat(UserContext.get()).isNull();
            }
            verify(verifier, times(2)).authenticate("Bearer A");
            mvc.perform(get("/admin/api/v1/av/traces").header(WORKSPACE,"wA")
                    .header("Authorization","Bearer audit").header("X-CE-Order-Reference","orderA"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.data[0].reason").value("TIMEOUT"));
            assertThat(UserContext.get()).isNull();
        });
    }

    @Test void rejectsAmbiguityUnavailableIdentityAndMissingPermissionsWithoutRetainingCaller() {
        enabled().run(ctx -> {
            var verifier = ctx.getBean(VerifiedAdminIdentityClient.class);
            when(verifier.authenticate("Bearer A")).thenReturn(operator("A","fin"));
            when(verifier.authenticate("Bearer ops")).thenReturn(operator("A","ops"));
            when(verifier.authenticate("Bearer down")).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
            var mvc = MockMvcBuilders.webAppContextSetup(ctx).build();
            mvc.perform(get(PATH).header("Authorization","Bearer A","Bearer A").header(WORKSPACE,"wA"))
                    .andExpect(status().isUnauthorized());
            verifyNoInteractions(verifier);
            for (String[] targets : new String[][]{{"wB"},{"wa"},{"wA","wA"},{"wA,wB"}}) {
                mvc.perform(get(PATH).header("Authorization","Bearer A").header(WORKSPACE,(Object[]) targets))
                        .andExpect(status().isForbidden()).andExpect(header().string("Cache-Control","no-store"));
            }
            mvc.perform(get(PATH).header("Authorization","Bearer A")).andExpect(status().isForbidden());
            mvc.perform(get(PATH).header("Authorization","Bearer ops").header(WORKSPACE,"wA")).andExpect(status().isForbidden());
            mvc.perform(get(PATH).header("Authorization","Bearer A").header(WORKSPACE,"wA").param("tenant","T"))
                    .andExpect(status().isBadRequest());
            mvc.perform(get(PATH).header("Authorization","Bearer A").header(WORKSPACE,"wA").param("page","0","1"))
                    .andExpect(status().isBadRequest());
            UserContext.set(operator("stale","sys_admin"));
            mvc.perform(get(PATH).header("Authorization","Bearer down").header(WORKSPACE,"wA"))
                    .andExpect(status().isServiceUnavailable());
            assertThat(UserContext.get()).isNull();
            mvc.perform(get(PATH).header("Authorization","Bearer A").header(WORKSPACE,"wA"))
                    .andExpect(status().isServiceUnavailable());
            assertThat(UserContext.get()).isNull();
        });
    }
}
