package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnership;
import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnershipRepository;
import com.deepcommerce.configuration.domain.ownership.ConfigurationDraftScope;
import com.deepcommerce.configuration.domain.repository.ConfigEntryRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DraftIsolationTest {
    private static final String API = "/internal/management/configuration-drafts";
    private static final String A = "Bearer fixture-a";
    private static final String B = "Bearer fixture-b";
    private static final TransactionScope FIRST = workspace("T1", "M1");
    private static final TransactionScope SECOND = workspace("T2", "M1");
    private final VerifiedAdminIdentityClient identities = mock(VerifiedAdminIdentityClient.class);
    private final LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
    private EmbeddedDatabase database;
    private ManagementConfigurationDrafts drafts;
    private ConfigEntryRepository entries;
    private ConfigEntryOwnershipRepository owners;
    private TransactionTemplate transactions;
    private MockMvc mvc;

    private static TransactionScope workspace(String tenant, String maison) {
        return TransactionScope.builder().tenantId(tenant).maisonId(maison)
                .marketId("CN").sellingEntityId("same-seller").build();
    }

    private static UserContext operator(TransactionScope scope, String role) {
        return UserContext.builder().userId("operator").roles(Set.of(role)).activeTransactionScope(scope).build();
    }

    private static ConfigurationDraftAssignments.Grant grant(TransactionScope scope) {
        return new ConfigurationDraftAssignments.Grant("operator",
                new ConfigurationDraftScope(scope.tenantId(), scope.maisonId()));
    }

    @Test
    void unrelatedIntegrityErrorsStayGeneric() {
        var endpoint = new ManagementConfigurationDraftEndpoint(drafts, new ObjectMapper());
        var constraint = new org.hibernate.exception.ConstraintViolationException(
                "private", new java.sql.SQLException(), "uk_config_draft_scope_key_other");
        var response = endpoint.constraintFailure(
                new org.springframework.dao.DataIntegrityViolationException("private", constraint));
        assertEquals(500, response.getStatusCode().value());
        assertEquals("no-store", response.getHeaders().getCacheControl());
    }

    @BeforeEach
    void setup() {
        database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        factory.setDataSource(database);
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setManagedTypes(PersistenceManagedTypes.of(ConfigEntry.class.getName(), ConfigEntryOwnership.class.getName()));
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
        factory.afterPropertiesSet();
        var emf = factory.getObject();
        var repositories = new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(emf));
        entries = repositories.getRepository(ConfigEntryRepository.class);
        owners = repositories.getRepository(ConfigEntryOwnershipRepository.class);
        var manager = new JpaTransactionManager(emf);
        transactions = new TransactionTemplate(manager);
        var beans = new DefaultListableBeanFactory();
        ConfigurationDraftAssignments assignments = () -> Optional.of(
                new ConfigurationDraftAssignments.Snapshot(Set.of(grant(FIRST), grant(SECOND))));
        beans.registerSingleton("assignments", assignments);
        when(identities.authenticate(A)).thenReturn(operator(FIRST, "integrator"));
        when(identities.authenticate(B)).thenReturn(operator(SECOND, "integrator"));
        drafts = new ManagementConfigurationDrafts(identities, beans.getBeanProvider(ConfigurationDraftAssignments.class),
                entries, owners, manager);
        mvc = MockMvcBuilders.standaloneSetup(new ManagementConfigurationDraftEndpoint(drafts, new ObjectMapper())).build();
    }

    @AfterEach
    void close() {
        factory.destroy();
        if (database != null) database.shutdown();
    }

    @Test
    void sameKeyIsScopedBeforePagingAndCrossWorkspaceIdsCannotBeReadOrWritten() throws Exception {
        var b = drafts.createActiveDraft(B, "payment", "B-only", null);
        var a = drafts.createActiveDraft(A, "payment", "A-only", null);
        mvc.perform(get(API).header("Authorization", A).header("X-Channel", "ADMIN")
                        .header("X-CE-Tenant-Id", "T2").param("size", "1"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.data[0].value").value("A-only"));
        mvc.perform(get(API + "/" + b.getId()).header("Authorization", A).header("X-Channel", "ADMIN"))
                .andExpect(status().isNotFound()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(put(API + "/" + b.getId()).header("Authorization", A).header("X-Channel", "ADMIN")
                        .contentType("application/json").content("{\"value\":\"changed\",\"expectedVersion\":0}"))
                .andExpect(status().isNotFound());
        assertEquals("B-only", drafts.findActiveDraft(B, b.getId()).getConfigValue());
        assertEquals("A-only", drafts.findActiveDraft(A, a.getId()).getConfigValue());
    }

    @Test
    void invalidOrUnassignedWorkspaceAndViewOnlyWritesAreDenied() {
        for (var identity : new UserContext[]{operator(null, "sys_admin"),
                operator(workspace("T1", "M2"), "sys_admin"), operator(FIRST, "auditor")}) {
            when(identities.authenticate(A)).thenReturn(identity);
            assertEquals(DcErrorCode.FORBIDDEN, assertThrows(DcException.class,
                    () -> drafts.createActiveDraft(A, "payment", "blocked", null)).getErrorCode());
        }
        assertEquals(0, entries.count());
    }

    @Test
    void unavailableOrAmbiguousGrantsCannotFallBackToAdministratorPrivileges() throws Exception {
        when(identities.authenticate(A)).thenReturn(operator(FIRST, "sys_admin"));
        for (int sources = 0; sources <= 2; sources++) {
            var beans = new DefaultListableBeanFactory();
            if (sources > 0) {
                ConfigurationDraftAssignments unavailable = Optional::empty;
                beans.registerSingleton("unavailable", unavailable);
            }
            if (sources > 1) {
                ConfigurationDraftAssignments permissive = () -> Optional.of(
                        new ConfigurationDraftAssignments.Snapshot(Set.of(grant(FIRST))));
                beans.registerSingleton("permissive", permissive);
            }
            var service = new ManagementConfigurationDrafts(identities,
                    beans.getBeanProvider(ConfigurationDraftAssignments.class), entries, owners,
                    transactions.getTransactionManager());
            var api = MockMvcBuilders.standaloneSetup(
                    new ManagementConfigurationDraftEndpoint(service, new ObjectMapper())).build();
            api.perform(post(API).header("Authorization", A).header("X-Channel", "ADMIN")
                            .contentType("application/json").content("{\"key\":\"k\",\"value\":\"v\"}"))
                    .andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control", "no-store"));
            api.perform(get(API).header("Authorization", A).header("X-Channel", "ADMIN"))
                    .andExpect(status().isServiceUnavailable());
        }
        assertEquals(0, entries.count());
    }

    @Test
    void duplicateAssignmentRollsBackTheEntryAndUnownedRowsAreInvisible() {
        drafts.createActiveDraft(A, "payment", "original", null);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> drafts.createActiveDraft(A, "payment", "duplicate", null));
        assertEquals(1, entries.count());
        transactions.executeWithoutResult(status -> {
            var orphan = new ConfigEntry();
            orphan.setConfigKey("unowned");
            orphan.setScope("TENANT");
            entries.save(orphan);
            var wrong = new ConfigEntry();
            wrong.setConfigKey("group");
            wrong.setScope("GROUP");
            entries.save(wrong);
            owners.save(new ConfigEntryOwnership(wrong.getId(), grant(FIRST).scope(), "group"));
        });
        assertEquals(3, entries.count());
        assertEquals(1, drafts.pageActiveDrafts(A, PageRequest.of(0, 1)).getTotalElements());
    }

    @Test
    void twoWritersWithOneBaseVersionProduceOneChange() throws Exception {
        var draft = drafts.createActiveDraft(A, "payment", "initial", null);
        var start = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<String> update = () -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    drafts.updateActiveDraft(A, draft.getId(), draft.getVersion(), UUID.randomUUID().toString(), null);
                    return "updated";
                } catch (DcException conflict) {
                    return conflict.getErrorCode().name();
                }
            };
            var first = pool.submit(update);
            var second = pool.submit(update);
            assertEquals(Set.of("updated", "CONFLICT"),
                    Set.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)));
            assertEquals(draft.getVersion() + 1, drafts.findActiveDraft(A, draft.getId()).getVersion());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void httpCreateAndUpdatePinTheVersionAndRejectDuplicatesWithoutOverwriting() throws Exception {
        var create = "{\"key\":\"payment\",\"value\":\"first\"}";
        var response = mvc.perform(post(API).header("Authorization", A).header("X-Channel", "ADMIN")
                        .contentType("application/json").content(create))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.version").value(0))
                .andReturn().getResponse();
        var id = new ObjectMapper().readTree(response.getContentAsString()).at("/data/id").longValue();
        mvc.perform(put(API + "/" + id).header("Authorization", A).header("X-Channel", "ADMIN")
                        .contentType("application/json").content("{\"value\":\"second\",\"expectedVersion\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(1));
        mvc.perform(put(API + "/" + id).header("Authorization", A).header("X-Channel", "ADMIN")
                        .contentType("application/json").content("{\"value\":\"stale\",\"expectedVersion\":0}"))
                .andExpect(status().isConflict()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post(API).header("Authorization", A).header("X-Channel", "ADMIN")
                        .contentType("application/json").content(create))
                .andExpect(status().isConflict());
        assertEquals(1, entries.count());
        assertEquals("second", drafts.findActiveDraft(A, id).getConfigValue());
    }

    @Test
    void requestCannotInjectOwnershipOrSkipVersionChecking() throws Exception {
        mvc.perform(post(API).header("Authorization", A).header("X-Channel", "ADMIN")
                        .contentType("application/json").content("{\"key\":\"k\",\"value\":\"v\",\"tenant\":\"T2\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(API + "/1").header("Authorization", A).header("X-Channel", "ADMIN")
                        .contentType("application/json").content("{\"value\":\"replacement\"}"))
                .andExpect(status().isBadRequest());
        assertEquals(0, entries.count());
    }
}
