package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.apps.management.ManagementRuntimeApplication;
import com.deepcommerce.configuration.domain.repository.ConfigEntryRepository;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = ManagementRuntimeApplication.class, properties = {
        "spring.main.web-application-type=servlet",
        "spring.config.name=management-runtime", "spring.application.name=management-runtime",
        "spring.datasource.url=jdbc:h2:mem:draft_wiring;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.cloud.discovery.enabled=false", "spring.cloud.consul.enabled=false",
        "grpc.server.port=-1", "spring.autoconfigure.exclude=org.springframework.boot.actuate.autoconfigure.tracing.BraveAutoConfiguration",
        "ce.configuration-drafts.http.enabled=true",
        "ce.management.operator-assignments.drafts.enabled=true",
        "ce.management.operator-assignments.drafts.grants[0].subject=operator",
        "ce.management.operator-assignments.drafts.grants[0].tenant=T1",
        "ce.management.operator-assignments.drafts.grants[0].maison=M1"
})
@ActiveProfiles({"test", "management-api"})
class DraftRuntimeWiringTest {
    private static final String API = "/internal/management/configuration-drafts";
    @MockBean(name = "managementTopology") RabbitAdmin topology;
    @MockBean(name = "managementMigration") FlywayMigrationInitializer migration;
    @MockBean VerifiedAdminIdentityClient identities;
    @Autowired WebApplicationContext context;
    @Autowired ConfigEntryRepository entries;

    @Test
    void verifiedScopeAndDeploymentGrantMustAgreeBeforePersistence() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        when(identities.authenticate(null)).thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        when(identities.authenticate("Bearer first")).thenReturn(admin("T1"));
        when(identities.authenticate("Bearer second")).thenReturn(admin("T2"));
        mvc.perform(get(API).header("X-Channel", "ADMIN").header("X-Admin-User", "operator"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(API).header("Authorization", "Bearer second").header("X-Channel", "ADMIN")
                        .header("X-CE-Tenant-Id", "T1").contentType("application/json")
                        .content("{\"key\":\"payment\",\"value\":\"denied\"}"))
                .andExpect(status().isForbidden()).andExpect(header().string("Cache-Control", "no-store"));
        assertThat(entries.count()).isZero();
        mvc.perform(post(API).header("Authorization", "Bearer first").header("X-Channel", "ADMIN")
                        .contentType("application/json").content("{\"key\":\"payment\",\"value\":\"safe\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.version").value(0));
        mvc.perform(get(API).header("Authorization", "Bearer second").header("X-Channel", "ADMIN"))
                .andExpect(status().isForbidden());
        mvc.perform(get(API).header("Authorization", "Bearer first").header("X-Channel", "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.data[0].value").value("safe"));
    }

    private UserContext admin(String tenant) {
        return UserContext.builder().userId("operator").roles(Set.of("sys_admin")).activeTransactionScope(
                TransactionScope.builder().tenantId(tenant).maisonId("M1").marketId("CN")
                        .sellingEntityId("shared-seller").build()).build();
    }
}
