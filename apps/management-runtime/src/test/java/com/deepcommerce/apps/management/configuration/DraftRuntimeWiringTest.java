package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.apps.management.ManagementRuntimeApplication;
import com.deepcommerce.configuration.domain.repository.ConfigEntryRepository;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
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

@Testcontainers
@SpringBootTest(classes = ManagementRuntimeApplication.class, properties = {
        "spring.main.web-application-type=servlet",
        "spring.config.name=management-runtime",
        "spring.cloud.discovery.enabled=false", "spring.cloud.consul.enabled=false",
        "ce.configuration-drafts.http.enabled=true",
        "ce.management.operator-assignments.drafts.enabled=true",
        "ce.management.operator-assignments.drafts.grants[0].subject=operator",
        "ce.management.operator-assignments.drafts.grants[0].tenant=T1",
        "ce.management.operator-assignments.drafts.grants[0].maison=M1",
        "ce.management.operator-assignments.drafts.grants[1].subject=operator",
        "ce.management.operator-assignments.drafts.grants[1].tenant=t1",
        "ce.management.operator-assignments.drafts.grants[1].maison=M1",
        "ce.management.operator-assignments.drafts.grants[2].subject=operator",
        "ce.management.operator-assignments.drafts.grants[2].tenant=T1",
        "ce.management.operator-assignments.drafts.grants[2].maison=Ḿ1"
})
@ActiveProfiles("management-api")
class DraftRuntimeWiringTest {
    private static final String API = "/internal/management/configuration-drafts";
    @Container static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");
    @Container static final RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:3.12-management-alpine");

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry properties) {
        properties.add("CE_MANAGEMENT_DB_URL", mysql::getJdbcUrl);
        properties.add("CE_MANAGEMENT_DB_USER", mysql::getUsername);
        properties.add("CE_MANAGEMENT_DB_PASSWORD", mysql::getPassword);
        properties.add("CE_MANAGEMENT_MQ_HOST", broker::getHost);
        properties.add("CE_MANAGEMENT_MQ_PORT", broker::getAmqpPort);
        properties.add("CE_MANAGEMENT_MQ_USER", broker::getAdminUsername);
        properties.add("CE_MANAGEMENT_MQ_PASSWORD", broker::getAdminPassword);
    }

    @Autowired RabbitAdmin topology;
    @Autowired JdbcTemplate jdbc;
    @MockBean VerifiedAdminIdentityClient identities;
    @Autowired WebApplicationContext context;
    @Autowired ConfigEntryRepository entries;

    @Test
    void usesMigratedManagementDatabaseAndDeclaredQueues() {
        assertThat(context.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = 1 "
                + "ORDER BY installed_rank", String.class)).startsWith("1", "2", "3", "4", "5", "6", "7");
        assertThat(topology.getQueueInfo("dlq.domain.events")).isNotNull();
    }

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

    @AfterEach
    void removeTestDrafts() {
        jdbc.update("DELETE FROM config_entry_ownership WHERE config_key='payment'");
        jdbc.update("DELETE FROM config_entries WHERE config_key='payment'");
    }

    @Test
    void sameKeyStaysSeparateForCaseAndAccentDistinctWorkspaces() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        when(identities.authenticate(null)).thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        when(identities.authenticate("Bearer case")).thenReturn(admin("t1"));
        when(identities.authenticate("Bearer accent")).thenReturn(admin("T1", "Ḿ1"));
        when(identities.authenticate("Bearer base")).thenReturn(admin("T1"));
        mvc.perform(post(API).header("Authorization", "Bearer base").header("X-Channel", "ADMIN")
                        .contentType("application/json").content("""
                                {"key":"payment","value":"base"}
                                """))
                .andExpect(status().isCreated());
        for (String token : java.util.List.of("case", "accent")) {
            mvc.perform(post(API).header("Authorization", "Bearer " + token).header("X-Channel", "ADMIN")
                            .contentType("application/json").content("""
                                    {"key":"payment","value":"%s"}
                                    """.formatted(token)))
                    .andExpect(status().isCreated());
            var result = mvc.perform(get(API).param("size", "1").header("Authorization", "Bearer " + token)
                            .header("X-Channel", "ADMIN"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
                    .andExpect(jsonPath("$.data.data[0].value").value(token)).andReturn();
            mvc.perform(get(API).header("X-Channel", "ADMIN"))
                    .andExpect(status().isUnauthorized()).andExpect(header().string("Cache-Control", "no-store"));
            mvc.perform(get(API).header("Authorization", "Bearer base").header("X-Channel", "ADMIN"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
                    .andExpect(jsonPath("$.data.data[0].value").value("base"));
            long id = context.getBean(com.fasterxml.jackson.databind.ObjectMapper.class)
                    .readTree(result.getResponse().getContentAsByteArray()).at("/data/data/0/id").longValue();
            assertThat(id).isPositive();
            mvc.perform(get(API + "/{id}", id).header("Authorization", "Bearer base").header("X-Channel", "ADMIN"))
                    .andExpect(status().isNotFound());
            mvc.perform(put(API + "/{id}", id).header("Authorization", "Bearer base").header("X-Channel", "ADMIN")
                            .contentType("application/json").content("""
                                    {"expectedVersion":0,"value":"wrong"}
                                    """))
                    .andExpect(status().isNotFound());
            mvc.perform(get(API + "/{id}", id).header("Authorization", "Bearer " + token).header("X-Channel", "ADMIN"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.value").value(token))
                    .andExpect(jsonPath("$.data.version").value(0));
        }
    }

    private UserContext admin(String tenant) {
        return admin(tenant, "M1");
    }

    private UserContext admin(String tenant, String maison) {
        return UserContext.builder().userId("operator").roles(Set.of("sys_admin")).activeTransactionScope(
                TransactionScope.builder().tenantId(tenant).maisonId(maison).marketId("CN")
                        .sellingEntityId("shared-seller").build()).build();
    }
}
